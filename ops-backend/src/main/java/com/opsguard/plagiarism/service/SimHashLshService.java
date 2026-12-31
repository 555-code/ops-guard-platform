package com.opsguard.plagiarism.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.common.exception.BizException;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.plagiarism.entity.OpsPlagiarismRecord;
import com.opsguard.plagiarism.entity.OpsSimhashIndex;
import com.opsguard.plagiarism.mapper.OpsPlagiarismRecordMapper;
import com.opsguard.plagiarism.mapper.OpsSimhashIndexMapper;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.*;

/**
 * 同学 C 核心算法模块：纯全文级 64 位 SimHash + 4×16 LSH 分段桶查重与相似文档召回引擎。
 *
 * <p>处理链路：特征提取(分词/停用词/TF) → 64 位 SimHash → LSH 4 桶召回候选 →
 * 海明距离精算排序 → 写入 SimHash 索引与查重记录。</p>
 */
@Service
public class SimHashLshService {

    private final OpsSimhashIndexMapper simhashIndexMapper;
    private final OpsPlagiarismRecordMapper plagiarismRecordMapper;
    private final OpsDocumentMapper documentMapper;
    private final OpsProperties opsProperties;
    private final ObjectMapper objectMapper;
    private final SimHashAlgorithm simHashAlgorithm;

    @Autowired
    public SimHashLshService(
            OpsSimhashIndexMapper simhashIndexMapper,
            OpsPlagiarismRecordMapper plagiarismRecordMapper,
            OpsDocumentMapper documentMapper,
            OpsProperties opsProperties,
            ObjectMapper objectMapper,
            SimHashAlgorithm simHashAlgorithm
    ) {
        this.simhashIndexMapper = simhashIndexMapper;
        this.plagiarismRecordMapper = plagiarismRecordMapper;
        this.documentMapper = documentMapper;
        this.opsProperties = opsProperties;
        this.objectMapper = objectMapper;
        this.simHashAlgorithm = simHashAlgorithm;
    }

    /** 兼容原有五参构造（单元测试或外部调用方无需显式传入算法组件）。 */
    public SimHashLshService(
            OpsSimhashIndexMapper simhashIndexMapper,
            OpsPlagiarismRecordMapper plagiarismRecordMapper,
            OpsDocumentMapper documentMapper,
            OpsProperties opsProperties,
            ObjectMapper objectMapper
    ) {
        this(simhashIndexMapper, plagiarismRecordMapper, documentMapper, opsProperties, objectMapper, new SimHashAlgorithm());
    }

    /**
     * 对指定文档执行：特征提取 -> 64位 SimHash -> LSH 4桶召回 -> 海明距离精算 -> 落库索引与查重报告。
     * 参数 taskId 可为 null（文档管理模块直接上传/重新查重时没有联合分析任务）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> checkAndIndex(Long taskId, OpsDocument doc) {
        if (doc == null || doc.getId() == null) {
            throw new BizException(400, "待查重文档不存在");
        }
        if (doc.getPlainContent() == null || doc.getPlainContent().isBlank()) {
            throw new BizException(400, "文档正文为空，无法计算 SimHash 指纹");
        }
        long start = System.currentTimeMillis();
        Map<String, Integer> features = extractWeightedTokens(doc.getPlainContent());
        long hashVal = computeSimHash64(features);
        String hashHex = simHashAlgorithm.toHex(hashVal);
        int[] buckets = simHashAlgorithm.lshBuckets(hashVal);
        int b1 = buckets[0];
        int b2 = buckets[1];
        int b3 = buckets[2];
        int b4 = buckets[3];

        // 1. LSH 4 桶索引召回候选集合（OR 条件命中任一 16 位桶即召回，排除自身）
        //    鸽巢原理：海明距离 d<=3 时至少有一个 16 位桶完全相同。
        List<OpsSimhashIndex> candidates = new ArrayList<>(simhashIndexMapper.selectList(
                new LambdaQueryWrapper<OpsSimhashIndex>()
                        .ne(OpsSimhashIndex::getDocId, doc.getId())
                        .and(w -> w
                                .eq(OpsSimhashIndex::getBucket1, b1)
                                .or().eq(OpsSimhashIndex::getBucket2, b2)
                                .or().eq(OpsSimhashIndex::getBucket3, b3)
                                .or().eq(OpsSimhashIndex::getBucket4, b4)
                        )
        ));

        // 小样本演示兜底：若 4 桶严格命中不足 topK，补充最近 200 篇文档做全量海明距离精排
        int topK = Math.max(1, opsProperties.getPlagiarism().getTopK());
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
        int candidateCount = candidates.size();

        // 2. 计算海明距离并按距离升序（距离相同按文档ID升序）取 Top-K
        List<CandidateScore> scored = new ArrayList<>();
        for (OpsSimhashIndex cand : candidates) {
            if (cand.getSimhashVal() == null) {
                continue;
            }
            // MySQL BIGINT UNSIGNED 映射为 BigInteger，longValue() 得到相同 64 位位模式，可直接异或
            long candHash = cand.getSimhashVal().longValue();
            int dist = simHashAlgorithm.hammingDistance(hashVal, candHash);
            double sim = simHashAlgorithm.similarityPercent(dist);
            scored.add(new CandidateScore(cand.getDocId(), dist, sim));
        }
        scored.sort(Comparator.comparingInt(CandidateScore::getHammingDistance)
                .thenComparing(CandidateScore::getDocId, Comparator.nullsLast(Long::compareTo)));
        if (scored.size() > topK) {
            scored = new ArrayList<>(scored.subList(0, topK));
        }

        // 3. 组装相似历史文档详情
        List<MatchedDocItem> matchedDocs = new ArrayList<>();
        if (!scored.isEmpty()) {
            List<Long> ids = scored.stream().map(CandidateScore::getDocId).filter(Objects::nonNull).toList();
            Map<Long, OpsDocument> docMap = new HashMap<>();
            if (!ids.isEmpty()) {
                List<OpsDocument> docs = documentMapper.selectBatchIds(ids);
                if (docs != null) {
                    docs.forEach(d -> docMap.put(d.getId(), d));
                }
            }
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
        int alertThreshold = opsProperties.getPlagiarism().getAlertHammingThreshold();
        boolean isAlert = !matchedDocs.isEmpty() && minDist <= alertThreshold;

        // 4. 写入/更新当前文档的 SimHash + LSH 索引（按 doc_id upsert）
        OpsSimhashIndex indexEntity = upsertIndex(doc.getId(), hashVal, hashHex, buckets, features.size());

        // 5. 落库查重报告记录
        OpsPlagiarismRecord record = new OpsPlagiarismRecord();
        record.setTaskId(taskId);
        record.setDocId(doc.getId());
        record.setSimhashHex(hashHex);
        record.setCandidateCount(candidateCount);
        record.setMinHammingDistance(minDist);
        record.setMaxSimilarity(BigDecimal.valueOf(maxSim).setScale(2, RoundingMode.HALF_UP));
        record.setIsDuplicateAlert(isAlert ? 1 : 0);
        record.setMatchedDocsJson(toJsonQuietly(matchedDocs));
        record.setCostMs((int) Math.max(1, System.currentTimeMillis() - start));
        plagiarismRecordMapper.insert(record);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("recordId", record.getId());
        result.put("simhashHex", hashHex);
        result.put("candidateCount", candidateCount);
        result.put("minHammingDistance", minDist);
        result.put("maxSimilarity", maxSim);
        result.put("isAlert", isAlert);
        result.put("costMs", record.getCostMs());
        result.put("matchedDocs", matchedDocs);
        result.put("tokenCount", features.size());
        return result;
    }

    /**
     * 对已有文档重新执行一次查重（文档管理页面“重新查重”按钮使用）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> recheck(Long docId) {
        OpsDocument doc = documentMapper.selectById(docId);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        return checkAndIndex(null, doc);
    }

    /**
     * 仅为文档建立/刷新 SimHash+LSH 索引，不生成查重记录。
     * 用于启动时为历史种子文档补齐索引（文档入库时已有索引的会被跳过）。
     *
     * @return 16 位十六进制指纹；正文为空时返回 null
     */
    @Transactional(rollbackFor = Exception.class)
    public String indexDocumentOnly(OpsDocument doc) {
        if (doc == null || doc.getId() == null || doc.getPlainContent() == null || doc.getPlainContent().isBlank()) {
            return null;
        }
        Map<String, Integer> features = extractWeightedTokens(doc.getPlainContent());
        long hashVal = computeSimHash64(features);
        String hashHex = simHashAlgorithm.toHex(hashVal);
        int[] buckets = simHashAlgorithm.lshBuckets(hashVal);
        upsertIndex(doc.getId(), hashVal, hashHex, buckets, features.size());
        return hashHex;
    }

    private OpsSimhashIndex upsertIndex(Long docId, long hashVal, String hashHex, int[] buckets, int tokenCount) {
        OpsSimhashIndex existing = simhashIndexMapper.selectOne(
                new LambdaQueryWrapper<OpsSimhashIndex>().eq(OpsSimhashIndex::getDocId, docId)
        );
        OpsSimhashIndex indexEntity = existing != null ? existing : new OpsSimhashIndex();
        indexEntity.setDocId(docId);
        // BIGINT UNSIGNED 使用无符号十进制字符串构造 BigInteger，避免最高位为 1 时溢出
        indexEntity.setSimhashVal(new BigInteger(Long.toUnsignedString(hashVal)));
        indexEntity.setSimhashHex(hashHex);
        indexEntity.setBucket1(buckets[0]);
        indexEntity.setBucket2(buckets[1]);
        indexEntity.setBucket3(buckets[2]);
        indexEntity.setBucket4(buckets[3]);
        indexEntity.setTokenCount(tokenCount);
        if (existing == null) {
            simhashIndexMapper.insert(indexEntity);
        } else {
            simhashIndexMapper.updateById(indexEntity);
        }
        return indexEntity;
    }

    /** 特征分词与词权提取（委托给 SimHashAlgorithm，保留方法签名兼容）。 */
    public Map<String, Integer> extractWeightedTokens(String text) {
        return simHashAlgorithm.extractWeightedTokens(text);
    }

    /** 计算 64 位 SimHash 指纹（委托给 SimHashAlgorithm，保留方法签名兼容）。 */
    public long computeSimHash64(Map<String, Integer> weightedTokens) {
        return simHashAlgorithm.computeSimHash64(weightedTokens);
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
