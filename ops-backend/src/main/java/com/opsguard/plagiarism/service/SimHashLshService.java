package com.opsguard.plagiarism.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.plagiarism.entity.OpsPlagiarismRecord;
import com.opsguard.plagiarism.entity.OpsSimhashIndex;
import com.opsguard.plagiarism.mapper.OpsPlagiarismRecordMapper;
import com.opsguard.plagiarism.mapper.OpsSimhashIndexMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 同学 C 核心算法模块：纯全文级 64 位 SimHash + 4×16 LSH 分段桶查重与相似文档召回引擎
 */
@Service
public class SimHashLshService {

    private static final Pattern ASCII_TOKEN_PATTERN = Pattern.compile("[a-zA-Z0-9._-]{2,}");
    private static final Pattern CJK_BLOCK_PATTERN = Pattern.compile("[\\u4e00-\\u9fa5]{2,}");

    private final OpsSimhashIndexMapper simhashIndexMapper;
    private final OpsPlagiarismRecordMapper plagiarismRecordMapper;
    private final OpsDocumentMapper documentMapper;
    private final OpsProperties opsProperties;
    private final ObjectMapper objectMapper;

    public SimHashLshService(
            OpsSimhashIndexMapper simhashIndexMapper,
            OpsPlagiarismRecordMapper plagiarismRecordMapper,
            OpsDocumentMapper documentMapper,
            OpsProperties opsProperties,
            ObjectMapper objectMapper
    ) {
        this.simhashIndexMapper = simhashIndexMapper;
        this.plagiarismRecordMapper = plagiarismRecordMapper;
        this.documentMapper = documentMapper;
        this.opsProperties = opsProperties;
        this.objectMapper = objectMapper;
    }

    /**
     * 对指定文档执行：特征提取 -> 64位 SimHash -> LSH 4桶召回 -> 海明距离精算 -> 落库索引与查重报告
     */
    public Map<String, Object> checkAndIndex(Long taskId, OpsDocument doc) {
        long start = System.currentTimeMillis();
        Map<String, Integer> features = extractWeightedTokens(doc.getPlainContent());
        long hashVal = computeSimHash64(features);
        String hashHex = String.format("%016x", hashVal);

        int b1 = (int) ((hashVal >>> 48) & 0xFFFFL);
        int b2 = (int) ((hashVal >>> 32) & 0xFFFFL);
        int b3 = (int) ((hashVal >>> 16) & 0xFFFFL);
        int b4 = (int) (hashVal & 0xFFFFL);

        // 1. LSH 4 桶索引召回候选集合（排除自身）
        List<OpsSimhashIndex> candidates = simhashIndexMapper.selectList(
                new LambdaQueryWrapper<OpsSimhashIndex>()
                        .ne(OpsSimhashIndex::getDocId, doc.getId())
                        .and(w -> w
                                .eq(OpsSimhashIndex::getBucket1, b1)
                                .or().eq(OpsSimhashIndex::getBucket2, b2)
                                .or().eq(OpsSimhashIndex::getBucket3, b3)
                                .or().eq(OpsSimhashIndex::getBucket4, b4)
                        )
        );

        // 小样本演示兜底：若 4 桶严格命中不足 topK，补充最近 200 篇文档做全量海明距离精排
        int topK = opsProperties.getPlagiarism().getTopK();
        if (candidates.size() < topK) {
            Set<Long> seenDocIds = new HashSet<>();
            candidates.forEach(c -> seenDocIds.add(c.getDocId()));
            List<OpsSimhashIndex> recent = simhashIndexMapper.selectList(
                    new LambdaQueryWrapper<OpsSimhashIndex>()
                            .ne(OpsSimhashIndex::getDocId, doc.getId())
                            .orderByDesc(OpsSimhashIndex::getId)
                            .last("LIMIT 200")
            );
            for (OpsSimhashIndex idx : recent) {
                if (seenDocIds.add(idx.getDocId())) {
                    candidates.add(idx);
                }
            }
        }

        // 2. 计算海明距离并按距离升序取 Top-K
        List<CandidateScore> scored = new ArrayList<>();
        for (OpsSimhashIndex cand : candidates) {
            long candHash = cand.getSimhashVal().longValue();
            int dist = Long.bitCount(hashVal ^ candHash);
            double sim = BigDecimal.valueOf((64 - dist) * 100.0 / 64.0)
                    .setScale(2, RoundingMode.HALF_UP)
                    .doubleValue();
            scored.add(new CandidateScore(cand.getDocId(), dist, sim));
        }
        scored.sort(Comparator.comparingInt(CandidateScore::getHammingDistance));
        if (scored.size() > topK) {
            scored = scored.subList(0, topK);
        }

        // 3. 组装相似历史文档详情
        List<MatchedDocItem> matchedDocs = new ArrayList<>();
        if (!scored.isEmpty()) {
            List<Long> ids = scored.stream().map(CandidateScore::getDocId).toList();
            Map<Long, OpsDocument> docMap = new HashMap<>();
            documentMapper.selectBatchIds(ids).forEach(d -> docMap.put(d.getId(), d));
            for (CandidateScore s : scored) {
                OpsDocument matched = docMap.get(s.getDocId());
                if (matched != null) {
                    String content = matched.getPlainContent() == null ? "" : matched.getPlainContent();
                    String summary = content.length() > 160 ? content.substring(0, 160) + "..." : content;
                    matchedDocs.add(new MatchedDocItem(
                            matched.getId(),
                            matched.getTitle(),
                            s.getHammingDistance(),
                            s.getSimilarity(),
                            summary
                    ));
                }
            }
        }

        int minDist = matchedDocs.isEmpty() ? 64 : matchedDocs.get(0).getHammingDistance();
        double maxSim = matchedDocs.isEmpty() ? 0.0 : matchedDocs.get(0).getSimilarity();
        boolean isAlert = !matchedDocs.isEmpty() && minDist <= opsProperties.getPlagiarism().getAlertHammingThreshold();

        // 4. 写入当前文档的 SimHash + LSH 索引（upsert）
        OpsSimhashIndex existing = simhashIndexMapper.selectOne(
                new LambdaQueryWrapper<OpsSimhashIndex>().eq(OpsSimhashIndex::getDocId, doc.getId())
        );
        OpsSimhashIndex indexEntity = existing != null ? existing : new OpsSimhashIndex();
        indexEntity.setDocId(doc.getId());
        indexEntity.setSimhashVal(new BigInteger(Long.toUnsignedString(hashVal)));
        indexEntity.setSimhashHex(hashHex);
        indexEntity.setBucket1(b1);
        indexEntity.setBucket2(b2);
        indexEntity.setBucket3(b3);
        indexEntity.setBucket4(b4);
        indexEntity.setTokenCount(features.size());
        if (existing == null) {
            simhashIndexMapper.insert(indexEntity);
        } else {
            simhashIndexMapper.updateById(indexEntity);
        }

        // 5. 落库查重报告记录
        OpsPlagiarismRecord record = new OpsPlagiarismRecord();
        record.setTaskId(taskId);
        record.setDocId(doc.getId());
        record.setSimhashHex(hashHex);
        record.setCandidateCount(candidates.size());
        record.setMinHammingDistance(minDist);
        record.setMaxSimilarity(BigDecimal.valueOf(maxSim).setScale(2, RoundingMode.HALF_UP));
        record.setIsDuplicateAlert(isAlert ? 1 : 0);
        record.setMatchedDocsJson(toJsonQuietly(matchedDocs));
        record.setCostMs((int) Math.max(1, System.currentTimeMillis() - start));
        plagiarismRecordMapper.insert(record);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("recordId", record.getId());
        result.put("simhashHex", hashHex);
        result.put("candidateCount", candidates.size());
        result.put("minHammingDistance", minDist);
        result.put("maxSimilarity", maxSim);
        result.put("isAlert", isAlert);
        result.put("costMs", record.getCostMs());
        result.put("matchedDocs", matchedDocs);
        return result;
    }

    /**
     * [同学 C 扩展位] 特征分词与词权提取
     * 当前默认采用「中文 2-gram + 英文/设备型号词元 + 词频 TF」零外部字典基线；
     * 同学 C 可在此替换为 Jieba/HanLP 分词 + 运维停用词表 + TF-IDF 权重以进一步提升查重精度。
     */
    public Map<String, Integer> extractWeightedTokens(String text) {
        Map<String, Integer> freq = new HashMap<>();
        if (text == null || text.isBlank()) {
            return freq;
        }
        String normalized = text.toLowerCase(Locale.ROOT);

        Matcher asciiMatcher = ASCII_TOKEN_PATTERN.matcher(normalized);
        while (asciiMatcher.find()) {
            freq.merge(asciiMatcher.group(), 2, Integer::sum);
        }

        Matcher cjkMatcher = CJK_BLOCK_PATTERN.matcher(normalized);
        while (cjkMatcher.find()) {
            String block = cjkMatcher.group();
            for (int i = 0; i < block.length() - 1; i++) {
                String bigram = block.substring(i, i + 2);
                freq.merge(bigram, 1, Integer::sum);
            }
        }
        return freq;
    }

    /** 计算 64 位 SimHash 指纹（基于 FNV-1a 64-bit 哈希） */
    public long computeSimHash64(Map<String, Integer> weightedTokens) {
        if (weightedTokens.isEmpty()) {
            return 0L;
        }
        int[] vector = new int[64];
        for (Map.Entry<String, Integer> entry : weightedTokens.entrySet()) {
            long tokenHash = fnv1a64(entry.getKey());
            int weight = entry.getValue();
            for (int bit = 0; bit < 64; bit++) {
                if (((tokenHash >>> bit) & 1L) == 1L) {
                    vector[bit] += weight;
                } else {
                    vector[bit] -= weight;
                }
            }
        }
        long fingerprint = 0L;
        for (int bit = 0; bit < 64; bit++) {
            if (vector[bit] > 0) {
                fingerprint |= (1L << bit);
            }
        }
        return fingerprint;
    }

    private long fnv1a64(String data) {
        long hash = 0xcbf29ce484222325L;
        for (byte b : data.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xff);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    private String toJsonQuietly(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "[]";
        }
    }

    @Data
    @AllArgsConstructor
    private static class CandidateScore {
        private Long docId;
        private int hammingDistance;
        private double similarity;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class MatchedDocItem {
        private Long docId;
        private String title;
        private int hammingDistance;
        private double similarity;
        private String summary;
    }
}
