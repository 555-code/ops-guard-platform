package com.opsguard.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.rag.entity.KbKnowledgeChunk;
import com.opsguard.rag.mapper.KbKnowledgeChunkMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 同学 B 核心模块：安全知识库切片入库 + 混合检索（MySQL ngram 全文 + 内存余弦相似度 + RRF 融合排序）
 */
@Slf4j
@Service
public class HybridRagService {

    private static final int CHUNK_SIZE = 500;
    private static final int CHUNK_OVERLAP = 80;
    private static final double RRF_K = 60.0;

    private final KbKnowledgeChunkMapper chunkMapper;
    private final LlmStreamClient llmStreamClient;
    private final OpsProperties opsProperties;
    private final ObjectMapper objectMapper;

    public HybridRagService(
            KbKnowledgeChunkMapper chunkMapper,
            LlmStreamClient llmStreamClient,
            OpsProperties opsProperties,
            ObjectMapper objectMapper
    ) {
        this.chunkMapper = chunkMapper;
        this.llmStreamClient = llmStreamClient;
        this.opsProperties = opsProperties;
        this.objectMapper = objectMapper;
    }

    /** 将审核发布的运维文档自动按滑动窗口切片并写入安全知识库 */
    public int ingestDocumentToKb(OpsDocument doc, String deviceModelTag) {
        return ingestRawText(
                doc.getId(),
                doc.getTitle(),
                "CASE",
                deviceModelTag,
                doc.getPlainContent(),
                doc.getCreatorId()
        );
    }

    /** 将独立导入的安全规范 / 运维 SOP 切片入库（可选同步计算 Embedding） */
    public int ingestRawText(
            Long sourceDocId,
            String sourceTitle,
            String knowledgeType,
            String deviceModelTag,
            String plainText,
            Long creatorId
    ) {
        if (plainText == null || plainText.isBlank()) {
            return 0;
        }
        List<String> slices = splitWithOverlap(plainText.trim(), CHUNK_SIZE, CHUNK_OVERLAP);
        int idx = 0;
        for (String slice : slices) {
            KbKnowledgeChunk chunk = new KbKnowledgeChunk();
            chunk.setSourceDocId(sourceDocId);
            chunk.setSourceTitle(sourceTitle);
            chunk.setKnowledgeType(knowledgeType == null || knowledgeType.isBlank() ? "SOP" : knowledgeType);
            chunk.setDeviceModelTag(deviceModelTag);
            chunk.setChunkIndex(idx);
            chunk.setChunkTitle(sourceTitle + " · 片段#" + (idx + 1));
            chunk.setChunkContent(slice);
            chunk.setEnabled(1);
            chunk.setCreatorId(creatorId);

            double[] vec = llmStreamClient.embed(slice);
            if (vec != null) {
                chunk.setEmbeddingModel(opsProperties.getLlm().getEmbeddingModel());
                chunk.setEmbeddingJson(toJsonQuietly(vec));
            }
            chunkMapper.insert(chunk);
            idx++;
        }
        return idx;
    }

    /**
     * 混合检索：
     * 1) MySQL ngram 全文检索 Top-10（关键词/BM25 相关性）
     * 2) 应用层内存余弦相似度 Top-10（语义召回，当已配置 Embedding 时生效）
     * 3) RRF 倒数排名融合 + 命中设备型号标签微幅加权
     */
    public List<RetrievedChunk> hybridSearch(String query, String preferredModelCode, int topK) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Map<Long, KbKnowledgeChunk> chunkPool = new LinkedHashMap<>();
        Map<Long, Double> rrfScore = new HashMap<>();

        // 路 1：MySQL ngram 全文检索
        try {
            List<KbKnowledgeChunk> ftHits = chunkMapper.searchByFullText(query, 10);
            for (int i = 0; i < ftHits.size(); i++) {
                KbKnowledgeChunk c = ftHits.get(i);
                chunkPool.put(c.getId(), c);
                rrfScore.merge(c.getId(), 1.0 / (RRF_K + i + 1), Double::sum);
            }
        } catch (Exception ex) {
            log.warn("MySQL 全文检索执行跳过，回退基础查询: {}", ex.getMessage());
        }

        // 路 2：语义向量内存余弦相似度检索
        double[] queryVec = llmStreamClient.embed(query);
        if (queryVec != null) {
            List<KbKnowledgeChunk> embeddedChunks = chunkMapper.selectList(
                    new LambdaQueryWrapper<KbKnowledgeChunk>()
                            .eq(KbKnowledgeChunk::getEnabled, 1)
                            .isNotNull(KbKnowledgeChunk::getEmbeddingJson)
            );
            List<Map.Entry<KbKnowledgeChunk, Double>> simList = new ArrayList<>();
            for (KbKnowledgeChunk c : embeddedChunks) {
                double[] docVec = parseVector(c.getEmbeddingJson());
                if (docVec != null && docVec.length == queryVec.length) {
                    simList.add(Map.entry(c, cosineSimilarity(queryVec, docVec)));
                }
            }
            simList.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
            int limit = Math.min(10, simList.size());
            for (int i = 0; i < limit; i++) {
                KbKnowledgeChunk c = simList.get(i).getKey();
                chunkPool.putIfAbsent(c.getId(), c);
                rrfScore.merge(c.getId(), 1.0 / (RRF_K + i + 1), Double::sum);
            }
        }

        // 若双路均未命中且知识库已有数据，兜底取最近同型号/最新切片防止冷启动全空
        if (chunkPool.isEmpty()) {
            List<KbKnowledgeChunk> fallback = chunkMapper.selectList(
                    new LambdaQueryWrapper<KbKnowledgeChunk>()
                            .eq(KbKnowledgeChunk::getEnabled, 1)
                            .eq(preferredModelCode != null && !preferredModelCode.isBlank(),
                                    KbKnowledgeChunk::getDeviceModelTag, preferredModelCode)
                            .orderByDesc(KbKnowledgeChunk::getId)
                            .last("LIMIT " + topK)
            );
            for (int i = 0; i < fallback.size(); i++) {
                KbKnowledgeChunk c = fallback.get(i);
                chunkPool.put(c.getId(), c);
                rrfScore.put(c.getId(), 1.0 / (RRF_K + i + 10));
            }
        }

        // 设备型号精确匹配加权
        if (preferredModelCode != null && !preferredModelCode.isBlank()) {
            for (KbKnowledgeChunk c : chunkPool.values()) {
                if (preferredModelCode.equalsIgnoreCase(c.getDeviceModelTag())) {
                    rrfScore.merge(c.getId(), 0.015, Double::sum);
                }
            }
        }

        return rrfScore.entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .limit(topK)
                .map(e -> {
                    KbKnowledgeChunk c = chunkPool.get(e.getKey());
                    return new RetrievedChunk(
                            c.getId(),
                            c.getChunkTitle() != null ? c.getChunkTitle() : c.getSourceTitle(),
                            c.getSourceTitle(),
                            c.getKnowledgeType(),
                            c.getChunkContent(),
                            Math.round(e.getValue() * 10000.0) / 10000.0
                    );
                })
                .toList();
    }

    private List<String> splitWithOverlap(String text, int size, int overlap) {
        List<String> chunks = new ArrayList<>();
        int len = text.length();
        if (len <= size) {
            chunks.add(text);
            return chunks;
        }
        int step = Math.max(1, size - overlap);
        for (int start = 0; start < len; start += step) {
            int end = Math.min(len, start + size);
            chunks.add(text.substring(start, end));
            if (end >= len) {
                break;
            }
        }
        return chunks;
    }

    private double cosineSimilarity(double[] a, double[] b) {
        double dot = 0.0, normA = 0.0, normB = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0.0 || normB == 0.0) {
            return 0.0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private double[] parseVector(String json) {
        try {
            return objectMapper.readValue(json, double[].class);
        } catch (Exception ex) {
            return null;
        }
    }

    private String toJsonQuietly(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return null;
        }
    }

    @Data
    @AllArgsConstructor
    public static class RetrievedChunk {
        private Long chunkId;
        private String title;
        private String sourceTitle;
        private String knowledgeType;
        private String content;
        private double score;
    }
}
