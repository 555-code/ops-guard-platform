package com.opsguard.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.common.exception.BizException;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.rag.entity.KbKnowledgeChunk;
import com.opsguard.rag.mapper.KbKnowledgeChunkMapper;
import jakarta.annotation.PostConstruct;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 同学 B 核心模块：安全知识库智能切片入库 + 内存向量缓存 + 混合检索（MySQL ngram 全文 + 内存余弦相似度 + RRF 融合排序）
 */
@Slf4j
@Service
public class HybridRagService {

    static final int CHUNK_SIZE = 500;
    static final int CHUNK_OVERLAP = 80;
    static final double RRF_K = 60.0;
    private static final double VECTOR_WEIGHT = 1.15;
    private static final double KEYWORD_FALLBACK_WEIGHT = 0.55;
    private static final double MODEL_TAG_BOOST = 0.015;
    private static final double MIN_COSINE_SIMILARITY = 0.22;

    private static final Pattern TECH_TERM_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{2,}");
    private static final Pattern CJK_SEQ_PATTERN = Pattern.compile("[\\u4e00-\\u9fa5]{2,}");

    private final KbKnowledgeChunkMapper chunkMapper;
    private final LlmStreamClient llmStreamClient;
    private final OpsProperties opsProperties;
    private final ObjectMapper objectMapper;

    /** 启动预热并随增删改实时同步的内存向量缓存（几百条切片全量余弦检索 < 5ms） */
    private final Map<Long, CachedVector> vectorCache = new ConcurrentHashMap<>();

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

    @PostConstruct
    public void initVectorCacheOnBoot() {
        try {
            refreshVectorCache();
        } catch (Exception ex) {
            log.warn("启动加载知识库向量缓存跳过（表尚未初始化时正常）: {}", ex.getMessage());
        }
    }

    /** 重新从 MySQL 加载已启用且含向量的切片至内存缓存 */
    public int refreshVectorCache() {
        List<KbKnowledgeChunk> rows = chunkMapper.selectList(
                new LambdaQueryWrapper<KbKnowledgeChunk>()
                        .eq(KbKnowledgeChunk::getEnabled, 1)
                        .isNotNull(KbKnowledgeChunk::getEmbeddingJson)
        );
        Map<Long, CachedVector> fresh = new HashMap<>();
        for (KbKnowledgeChunk row : rows) {
            double[] vec = parseVector(row.getEmbeddingJson());
            if (vec != null && vec.length > 0) {
                fresh.put(row.getId(), new CachedVector(row.getId(), vec, l2Norm(vec)));
            }
        }
        vectorCache.clear();
        vectorCache.putAll(fresh);
        log.info("安全知识库内存向量缓存已刷新，当前加载向量切片数: {}", vectorCache.size());
        return vectorCache.size();
    }

    /** 将审核发布的运维文档自动按段落/句子感知滑动窗口切片并写入安全知识库 */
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

    /** 将独立导入的安全规范 / 运维 SOP 切片入库并同步更新内存向量缓存 */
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
        String normalizedTitle = sourceTitle == null ? "未命名知识文档" : sourceTitle.trim();
        String normalizedTag = (deviceModelTag == null || deviceModelTag.isBlank()) ? null : deviceModelTag.trim();
        List<String> slices = splitWithOverlap(plainText.trim(), CHUNK_SIZE, CHUNK_OVERLAP);
        int idx = 0;
        for (String slice : slices) {
            KbKnowledgeChunk chunk = new KbKnowledgeChunk();
            chunk.setSourceDocId(sourceDocId);
            chunk.setSourceTitle(normalizedTitle);
            chunk.setKnowledgeType(knowledgeType == null || knowledgeType.isBlank() ? "SOP" : knowledgeType.trim());
            chunk.setDeviceModelTag(normalizedTag);
            chunk.setChunkIndex(idx);
            chunk.setChunkTitle(normalizedTitle + " · 片段#" + (idx + 1));
            chunk.setChunkContent(slice);
            chunk.setEnabled(1);
            chunk.setCreatorId(creatorId);

            double[] vec = llmStreamClient.embed(slice);
            if (vec != null && vec.length > 0) {
                chunk.setEmbeddingModel(opsProperties.getLlm().getEmbeddingModel());
                chunk.setEmbeddingJson(toJsonQuietly(vec));
            }
            chunkMapper.insert(chunk);
            if (vec != null && vec.length > 0 && chunk.getId() != null) {
                vectorCache.put(chunk.getId(), new CachedVector(chunk.getId(), vec, l2Norm(vec)));
            }
            idx++;
        }
        return idx;
    }

    /** 编辑知识切片内容、标签或启用状态，并自动同步向量缓存 */
    public KbKnowledgeChunk updateChunk(
            Long id,
            String chunkTitle,
            String knowledgeType,
            String deviceModelTag,
            String chunkContent,
            Integer enabled
    ) {
        KbKnowledgeChunk chunk = chunkMapper.selectById(id);
        if (chunk == null) {
            throw new BizException(404, "知识切片不存在");
        }
        boolean contentChanged = chunkContent != null && !chunkContent.isBlank()
                && !chunkContent.trim().equals(chunk.getChunkContent());

        if (chunkTitle != null && !chunkTitle.isBlank()) {
            chunk.setChunkTitle(chunkTitle.trim());
        }
        if (knowledgeType != null && !knowledgeType.isBlank()) {
            chunk.setKnowledgeType(knowledgeType.trim());
        }
        if (deviceModelTag != null) {
            chunk.setDeviceModelTag(deviceModelTag.isBlank() ? null : deviceModelTag.trim());
        }
        if (contentChanged) {
            chunk.setChunkContent(chunkContent.trim());
            double[] vec = llmStreamClient.embed(chunk.getChunkContent());
            if (vec != null && vec.length > 0) {
                chunk.setEmbeddingModel(opsProperties.getLlm().getEmbeddingModel());
                chunk.setEmbeddingJson(toJsonQuietly(vec));
            } else {
                chunk.setEmbeddingModel(null);
                chunk.setEmbeddingJson(null);
            }
        }
        if (enabled != null) {
            chunk.setEnabled(enabled == 1 ? 1 : 0);
        }
        chunkMapper.updateById(chunk);

        if (Integer.valueOf(1).equals(chunk.getEnabled()) && chunk.getEmbeddingJson() != null) {
            double[] vec = parseVector(chunk.getEmbeddingJson());
            if (vec != null && vec.length > 0) {
                vectorCache.put(chunk.getId(), new CachedVector(chunk.getId(), vec, l2Norm(vec)));
            }
        } else {
            vectorCache.remove(chunk.getId());
        }
        return chunk;
    }

    /** 删除知识切片并从向量缓存移除 */
    public void deleteChunk(Long id) {
        chunkMapper.deleteById(id);
        vectorCache.remove(id);
    }

    /** 为尚未向量化（或全部）的启用切片批量生成 Embedding 并刷新内存缓存 */
    public Map<String, Object> reindexEmbeddings(boolean forceAll) {
        if (!llmStreamClient.isEmbeddingConfigured()) {
            return Map.of(
                    "embeddingConfigured", false,
                    "processed", 0,
                    "succeeded", 0,
                    "cachedVectors", vectorCache.size(),
                    "message", "当前未配置 ops.llm.embedding-base-url / embedding-api-key，系统自动运行在 MySQL ngram + 关键词混合检索模式"
            );
        }
        LambdaQueryWrapper<KbKnowledgeChunk> wrapper = new LambdaQueryWrapper<KbKnowledgeChunk>()
                .eq(KbKnowledgeChunk::getEnabled, 1);
        if (!forceAll) {
            wrapper.isNull(KbKnowledgeChunk::getEmbeddingJson);
        }
        List<KbKnowledgeChunk> targets = chunkMapper.selectList(wrapper);
        int succeeded = 0;
        for (KbKnowledgeChunk c : targets) {
            double[] vec = llmStreamClient.embed(c.getChunkContent());
            if (vec != null && vec.length > 0) {
                c.setEmbeddingModel(opsProperties.getLlm().getEmbeddingModel());
                c.setEmbeddingJson(toJsonQuietly(vec));
                chunkMapper.updateById(c);
                vectorCache.put(c.getId(), new CachedVector(c.getId(), vec, l2Norm(vec)));
                succeeded++;
            }
        }
        return Map.of(
                "embeddingConfigured", true,
                "processed", targets.size(),
                "succeeded", succeeded,
                "cachedVectors", vectorCache.size(),
                "message", "批量向量化完成：处理 " + targets.size() + " 条，成功 " + succeeded + " 条"
        );
    }

    /** 查询知识库概览统计（总数、启用数、向量覆盖数、缓存数、按类型分布） */
    public Map<String, Object> getKbStats() {
        List<KbKnowledgeChunk> all = chunkMapper.selectList(
                new LambdaQueryWrapper<KbKnowledgeChunk>()
                        .select(KbKnowledgeChunk::getId, KbKnowledgeChunk::getKnowledgeType,
                                KbKnowledgeChunk::getDeviceModelTag, KbKnowledgeChunk::getEmbeddingModel,
                                KbKnowledgeChunk::getEnabled)
        );
        long enabledCount = 0;
        long vectorizedCount = 0;
        Map<String, Long> byType = new LinkedHashMap<>();
        Set<String> coveredModels = new LinkedHashSet<>();

        for (KbKnowledgeChunk c : all) {
            if (Integer.valueOf(1).equals(c.getEnabled())) {
                enabledCount++;
            }
            if (c.getEmbeddingModel() != null && !c.getEmbeddingModel().isBlank()) {
                vectorizedCount++;
            }
            String type = c.getKnowledgeType() == null ? "SOP" : c.getKnowledgeType();
            byType.merge(type, 1L, Long::sum);
            if (c.getDeviceModelTag() != null && !c.getDeviceModelTag().isBlank()) {
                coveredModels.add(c.getDeviceModelTag());
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalChunks", all.size());
        stats.put("enabledChunks", enabledCount);
        stats.put("vectorizedChunks", vectorizedCount);
        stats.put("cachedVectorCount", vectorCache.size());
        stats.put("embeddingConfigured", llmStreamClient.isEmbeddingConfigured());
        stats.put("coveredModelsCount", coveredModels.size());
        stats.put("byType", byType);
        return stats;
    }

    /**
     * 混合检索：
     * 1) 路 1：MySQL 8 ngram 全文检索 Top-10（BM25 相关性排序）
     * 2) 路 2：应用层内存向量缓存余弦相似度 Top-10（语义召回，已配置 Embedding 且存在向量缓存时生效）
     * 3) 路 3：型号编码/CVE/高信号词内存词法补全（当 ngram 对英文型号或短词召回不足时兜底）
     * 4) RRF 倒数排名融合 + 命中设备型号标签加权
     */
    public List<RetrievedChunk> hybridSearch(String query, String preferredModelCode, int topK) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        int safeTopK = Math.max(1, Math.min(topK, 20));
        String cleanedQuery = sanitizeFullTextQuery(query);

        Map<Long, KbKnowledgeChunk> chunkPool = new LinkedHashMap<>();
        Map<Long, Double> rrfScore = new HashMap<>();
        Map<Long, Integer> bm25RankMap = new HashMap<>();
        Map<Long, Integer> vectorRankMap = new HashMap<>();
        Map<Long, Double> cosineMap = new HashMap<>();

        // 路 1：MySQL ngram 全文检索
        if (!cleanedQuery.isBlank()) {
            try {
                List<KbKnowledgeChunk> ftHits = chunkMapper.searchByFullText(cleanedQuery, 10);
                for (int i = 0; i < ftHits.size(); i++) {
                    KbKnowledgeChunk c = ftHits.get(i);
                    chunkPool.put(c.getId(), c);
                    int rank = i + 1;
                    bm25RankMap.put(c.getId(), rank);
                    rrfScore.merge(c.getId(), 1.0 / (RRF_K + rank), Double::sum);
                }
            } catch (Exception ex) {
                log.warn("MySQL 全文检索执行跳过，回退内存词法检索: {}", ex.getMessage());
            }
        }

        // 路 2：语义向量内存余弦相似度检索（直接扫描内存 vectorCache，不读 DB LONGTEXT）
        boolean vectorUsed = false;
        double[] queryVec = llmStreamClient.embed(query);
        if (queryVec != null && queryVec.length > 0 && !vectorCache.isEmpty()) {
            vectorUsed = true;
            double queryNorm = l2Norm(queryVec);
            List<Map.Entry<Long, Double>> simList = new ArrayList<>();
            for (CachedVector cached : vectorCache.values()) {
                if (cached.vector().length == queryVec.length) {
                    double sim = cosineSimilarity(queryVec, queryNorm, cached.vector(), cached.norm());
                    if (sim >= MIN_COSINE_SIMILARITY) {
                        simList.add(Map.entry(cached.chunkId(), sim));
                    }
                }
            }
            simList.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
            int limit = Math.min(10, simList.size());
            List<Long> missingIds = new ArrayList<>();
            for (int i = 0; i < limit; i++) {
                Long cid = simList.get(i).getKey();
                int rank = i + 1;
                vectorRankMap.put(cid, rank);
                cosineMap.put(cid, simList.get(i).getValue());
                rrfScore.merge(cid, VECTOR_WEIGHT / (RRF_K + rank), Double::sum);
                if (!chunkPool.containsKey(cid)) {
                    missingIds.add(cid);
                }
            }
            if (!missingIds.isEmpty()) {
                List<KbKnowledgeChunk> loaded = chunkMapper.selectList(
                        new LambdaQueryWrapper<KbKnowledgeChunk>()
                                .select(KbKnowledgeChunk.class, info -> !"embedding_json".equals(info.getColumn()))
                                .eq(KbKnowledgeChunk::getEnabled, 1)
                                .in(KbKnowledgeChunk::getId, missingIds)
                );
                for (KbKnowledgeChunk c : loaded) {
                    chunkPool.put(c.getId(), c);
                }
            }
        }

        // 路 3：型号编码/CVE/关键词轻量词法补全（解决 ngram 对带连字符英文型号或极短查询漏召回问题）
        if (chunkPool.size() < safeTopK) {
            List<String> terms = extractHighSignalTerms(query, preferredModelCode);
            if (!terms.isEmpty()) {
                List<KbKnowledgeChunk> enabledChunks = chunkMapper.selectList(
                        new LambdaQueryWrapper<KbKnowledgeChunk>()
                                .select(KbKnowledgeChunk.class, info -> !"embedding_json".equals(info.getColumn()))
                                .eq(KbKnowledgeChunk::getEnabled, 1)
                                .orderByDesc(KbKnowledgeChunk::getId)
                                .last("LIMIT 200")
                );
                List<Map.Entry<KbKnowledgeChunk, Double>> kwScored = new ArrayList<>();
                for (KbKnowledgeChunk c : enabledChunks) {
                    double kwScore = scoreLexicalOverlap(c, terms);
                    if (kwScore > 0) {
                        kwScored.add(Map.entry(c, kwScore));
                    }
                }
                kwScored.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
                int limit = Math.min(10, kwScored.size());
                for (int i = 0; i < limit; i++) {
                    KbKnowledgeChunk c = kwScored.get(i).getKey();
                    chunkPool.putIfAbsent(c.getId(), c);
                    rrfScore.merge(c.getId(), KEYWORD_FALLBACK_WEIGHT / (RRF_K + i + 1), Double::sum);
                }
            }
        }

        // 若三路均未命中且知识库已有数据，兜底取同型号或最新切片防止冷启动空白
        boolean isFallbackOnly = false;
        if (chunkPool.isEmpty()) {
            isFallbackOnly = true;
            List<KbKnowledgeChunk> fallback = chunkMapper.selectList(
                    new LambdaQueryWrapper<KbKnowledgeChunk>()
                            .select(KbKnowledgeChunk.class, info -> !"embedding_json".equals(info.getColumn()))
                            .eq(KbKnowledgeChunk::getEnabled, 1)
                            .eq(preferredModelCode != null && !preferredModelCode.isBlank(),
                                    KbKnowledgeChunk::getDeviceModelTag, preferredModelCode)
                            .orderByDesc(KbKnowledgeChunk::getId)
                            .last("LIMIT " + safeTopK)
            );
            for (int i = 0; i < fallback.size(); i++) {
                KbKnowledgeChunk c = fallback.get(i);
                chunkPool.put(c.getId(), c);
                rrfScore.put(c.getId(), 1.0 / (RRF_K + i + 15));
            }
        }

        // 设备型号精确匹配加权
        if (preferredModelCode != null && !preferredModelCode.isBlank()) {
            for (KbKnowledgeChunk c : chunkPool.values()) {
                if (preferredModelCode.equalsIgnoreCase(c.getDeviceModelTag())) {
                    rrfScore.merge(c.getId(), MODEL_TAG_BOOST, Double::sum);
                }
            }
        }

        String mode = isFallbackOnly ? "FALLBACK" : (vectorUsed ? "HYBRID" : "FULLTEXT_ONLY");

        return rrfScore.entrySet().stream()
                .filter(e -> chunkPool.containsKey(e.getKey()))
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .limit(safeTopK)
                .map(e -> {
                    KbKnowledgeChunk c = chunkPool.get(e.getKey());
                    Double rawCos = cosineMap.get(c.getId());
                    Double roundedCos = rawCos == null ? null : Math.round(rawCos * 10000.0) / 10000.0;
                    return new RetrievedChunk(
                            c.getId(),
                            c.getChunkTitle() != null ? c.getChunkTitle() : c.getSourceTitle(),
                            c.getSourceTitle(),
                            c.getKnowledgeType(),
                            c.getDeviceModelTag(),
                            c.getChunkContent(),
                            Math.round(e.getValue() * 10000.0) / 10000.0,
                            bm25RankMap.get(c.getId()),
                            vectorRankMap.get(c.getId()),
                            roundedCos,
                            mode
                    );
                })
                .toList();
    }

    /**
     * 段落与句子边界感知的滑动窗口切片器：
     * 优先在段落换行、中文句号/分号/问号处切分，避免硬截断句子破坏检索语义。
     */
    public List<String> splitWithOverlap(String text, int size, int overlap) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return chunks;
        }
        String normalized = text.replace("\r\n", "\n").replace("\r", "\n").trim();
        int len = normalized.length();
        if (len <= size) {
            chunks.add(normalized);
            return chunks;
        }
        int safeOverlap = Math.min(overlap, Math.max(0, size / 3));
        int start = 0;
        while (start < len) {
            int maxEnd = Math.min(len, start + size);
            int end = maxEnd;
            if (maxEnd < len) {
                int minBoundary = start + (int) (size * 0.65);
                int boundary = findNaturalBoundary(normalized, minBoundary, maxEnd);
                if (boundary > minBoundary) {
                    end = boundary;
                }
            }
            String piece = normalized.substring(start, end).trim();
            if (!piece.isEmpty()) {
                chunks.add(piece);
            }
            if (end >= len) {
                break;
            }
            int nextStart = Math.max(start + 1, end - safeOverlap);
            start = nextStart;
        }
        return chunks;
    }

    private int findNaturalBoundary(String text, int minPos, int maxPos) {
        int paraBreak = text.lastIndexOf("\n\n", maxPos);
        if (paraBreak >= minPos) {
            return paraBreak;
        }
        int lineBreak = text.lastIndexOf('\n', maxPos);
        if (lineBreak >= minPos) {
            return lineBreak;
        }
        for (int i = maxPos - 1; i >= minPos; i--) {
            char ch = text.charAt(i);
            if (ch == '。' || ch == '；' || ch == '！' || ch == '？' || ch == '.' || ch == ';') {
                return i + 1;
            }
        }
        return -1;
    }

    private String sanitizeFullTextQuery(String query) {
        String cleaned = query.replaceAll("[\\r\\n\\t]+", " ")
                .replaceAll("[+*~<>()\"@]+", " ")
                .trim();
        return cleaned.length() > 160 ? cleaned.substring(0, 160) : cleaned;
    }

    private List<String> extractHighSignalTerms(String query, String preferredModelCode) {
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        if (preferredModelCode != null && !preferredModelCode.isBlank()) {
            terms.add(preferredModelCode.toLowerCase(Locale.ROOT));
        }
        Matcher tech = TECH_TERM_PATTERN.matcher(query);
        while (tech.find()) {
            terms.add(tech.group().toLowerCase(Locale.ROOT));
        }
        Matcher cjk = CJK_SEQ_PATTERN.matcher(query);
        while (cjk.find()) {
            String seq = cjk.group();
            if (seq.length() <= 6) {
                terms.add(seq);
            } else {
                // 长中文串抽取 2~4 字滑窗词段
                for (int i = 0; i + 2 <= Math.min(seq.length(), 18); i += 2) {
                    terms.add(seq.substring(i, Math.min(seq.length(), i + 2)));
                }
            }
        }
        return new ArrayList<>(terms);
    }

    private double scoreLexicalOverlap(KbKnowledgeChunk chunk, List<String> terms) {
        String title = ((chunk.getChunkTitle() != null ? chunk.getChunkTitle() : "")
                + " " + (chunk.getDeviceModelTag() != null ? chunk.getDeviceModelTag() : "")).toLowerCase(Locale.ROOT);
        String body = (chunk.getChunkContent() != null ? chunk.getChunkContent() : "").toLowerCase(Locale.ROOT);
        double score = 0.0;
        for (String t : terms) {
            if (t.length() < 2) {
                continue;
            }
            if (title.contains(t)) {
                score += 2.0;
            }
            if (body.contains(t)) {
                score += 1.0;
            }
        }
        return score;
    }

    public double cosineSimilarity(double[] a, double[] b) {
        if (a == null || b == null || a.length == 0 || a.length != b.length) {
            return 0.0;
        }
        return cosineSimilarity(a, l2Norm(a), b, l2Norm(b));
    }

    private double cosineSimilarity(double[] a, double normA, double[] b, double normB) {
        if (normA == 0.0 || normB == 0.0) {
            return 0.0;
        }
        double dot = 0.0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
        }
        return dot / (normA * normB);
    }

    private double l2Norm(double[] vec) {
        double sum = 0.0;
        for (double v : vec) {
            sum += v * v;
        }
        return Math.sqrt(sum);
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

    private record CachedVector(Long chunkId, double[] vector, double norm) {
    }

    @Data
    @AllArgsConstructor
    public static class RetrievedChunk {
        private Long chunkId;
        private String title;
        private String sourceTitle;
        private String knowledgeType;
        private String deviceModelTag;
        private String content;
        private double score;
        private Integer bm25Rank;
        private Integer vectorRank;
        private Double cosineSim;
        private String retrievalMode;
    }
}
