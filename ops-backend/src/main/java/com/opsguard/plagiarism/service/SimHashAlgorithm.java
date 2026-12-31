package com.opsguard.plagiarism.service;

import com.huaban.analysis.jieba.JiebaSegmenter;
import com.huaban.analysis.jieba.SegToken;
import com.opsguard.doc.service.TextNormalizer;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 同学 C 核心算法：64 位 SimHash 指纹计算 + 4×16 bit LSH 分桶。
 *
 * <p>算法流程与详细设计文档 5.3 节保持一致：
 * <ol>
 *   <li>去除 HTML/Markdown 标记与多余空白；</li>
 *   <li>英文/设备型号词元正则提取 + jieba 中文分词（SEARCH 模式）+ 中文 2-gram 兜底；</li>
 *   <li>过滤中英文停用词，按词频 TF 加权；</li>
 *   <li>对每个特征做 64 位 FNV-1a 哈希，按权重累加 64 维向量，正数置 1、非正数置 0 得到指纹；</li>
 *   <li>指纹均分为 4 段 16 位桶，供 LSH 召回使用。</li>
 * </ol>
 */
@Component
public class SimHashAlgorithm {

    /** 英文词元/设备型号（如 hw-s5735-l24t4s、10.10.1.11、stp）。 */
    private static final Pattern ASCII_TOKEN_PATTERN = Pattern.compile("[a-z0-9](?:[a-z0-9._/-]*[a-z0-9])?");
    /** 连续中文块，用于生成 2-gram 兜底特征，保证分词词典缺失时仍有稳定特征。 */
    private static final Pattern CJK_BLOCK_PATTERN = Pattern.compile("[\\u4e00-\\u9fa5]{2,}");
    private static final Pattern CJK_CHAR_PATTERN = Pattern.compile("[\\u4e00-\\u9fa5]");
    private static final Pattern PURE_NUMBER_PATTERN = Pattern.compile("\\d+");

    private static final JiebaSegmenter SEGMENTER = new JiebaSegmenter();

    /** 轻量中英文停用词表（不包含“故障/交换机/防火墙/巡检”等运维领域词）。 */
    private static final Set<String> STOPWORDS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "的", "了", "和", "与", "及", "或", "是", "在", "有", "为", "被", "把", "将", "对", "从", "向", "于", "以",
            "并", "而", "且", "但", "则", "其", "之", "这", "那", "此", "该", "各", "每", "某", "个", "中", "上", "下",
            "内", "外", "时", "后", "前", "间", "可", "可以", "可能", "能够", "需要", "应", "应该", "必须", "会", "能",
            "要", "我们", "你们", "他们", "它", "我方", "本次", "其中", "通过", "进行", "用于", "以及", "同时", "如果",
            "因为", "所以", "但是", "然后", "已经", "目前", "相关", "情况", "问题", "方式", "方法", "如下", "所示", "如图",
            "一个", "一些", "所有", "没有", "不是", "是否", "对于", "关于", "根据", "按照", "由于", "以便", "避免",
            "the", "a", "an", "and", "or", "but", "if", "then", "else", "of", "to", "in", "on", "at", "by", "for",
            "with", "from", "as", "is", "are", "was", "were", "be", "been", "being", "this", "that", "these", "those",
            "it", "its", "we", "you", "they", "he", "she", "his", "her", "their", "our", "your", "not", "no", "can",
            "could", "will", "would", "should", "may", "might", "must", "have", "has", "had", "do", "does", "did",
            "than", "too", "very", "so", "such", "into", "over", "under", "about", "after", "before", "between",
            "during", "through", "while", "when", "where", "which", "who", "whom", "what", "how", "why", "there"
    )));

    /**
     * 特征提取：返回 特征词 -> TF 权重。
     * 权重设置：英文/型号词元每次出现 +3；jieba 中文词每次 +2；中文 2-gram 每次 +1。
     */
    public Map<String, Integer> extractWeightedTokens(String text) {
        Map<String, Integer> freq = new HashMap<>();
        String normalized = TextNormalizer.normalizeForFeatures(text);
        if (normalized.isEmpty()) {
            return freq;
        }

        // 1. 英文词元 / 设备型号 / IP / 端口等 ASCII 特征
        Matcher asciiMatcher = ASCII_TOKEN_PATTERN.matcher(normalized);
        while (asciiMatcher.find()) {
            String token = asciiMatcher.group();
            if (token.length() < 2 || STOPWORDS.contains(token)) {
                continue;
            }
            if (PURE_NUMBER_PATTERN.matcher(token).matches() && token.length() <= 3) {
                continue;
            }
            freq.merge(token, 3, Integer::sum);
        }

        // 2. jieba 中文分词（SEARCH 模式会输出重叠细粒度词，更适合文本相似性检测）
        try {
            List<SegToken> segTokens = SEGMENTER.process(normalized, JiebaSegmenter.SegMode.SEARCH);
            for (SegToken segToken : segTokens) {
                if (segToken == null || segToken.word == null) {
                    continue;
                }
                String word = segToken.word.trim().toLowerCase(Locale.ROOT);
                if (word.length() < 2 || STOPWORDS.contains(word)) {
                    continue;
                }
                if (CJK_CHAR_PATTERN.matcher(word).find()) {
                    freq.merge(word, 2, Integer::sum);
                }
            }
        } catch (Throwable ignored) {
            // 极端情况下 jieba 词典初始化失败时仍保留英文词元与中文 2-gram 特征，不影响主流程
        }

        // 3. 中文 2-gram 兜底特征（提高对分词边界变化的鲁棒性）
        Matcher cjkMatcher = CJK_BLOCK_PATTERN.matcher(normalized);
        while (cjkMatcher.find()) {
            String block = cjkMatcher.group();
            for (int i = 0; i < block.length() - 1; i++) {
                String bigram = block.substring(i, i + 2);
                if (!STOPWORDS.contains(bigram)) {
                    freq.merge(bigram, 1, Integer::sum);
                }
            }
        }
        return freq;
    }

    /**
     * 64 位 SimHash：按权重累加 64 维向量，结果 > 0 的位为 1，否则为 0。
     */
    public long computeSimHash64(Map<String, Integer> weightedTokens) {
        if (weightedTokens == null || weightedTokens.isEmpty()) {
            return 0L;
        }
        int[] vector = new int[64];
        for (Map.Entry<String, Integer> entry : weightedTokens.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isEmpty() || entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            long tokenHash = fnv1a64(entry.getKey());
            int weight = Math.min(entry.getValue(), 1_000_000);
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

    /** 一步完成：文本 -> 加权特征 -> 64 位指纹。 */
    public long simHash64(String text) {
        return computeSimHash64(extractWeightedTokens(text));
    }

    /** 64 位 FNV-1a 哈希（FNV offset basis = 0xcbf29ce484222325，prime = 0x100000001b3）。 */
    public static long fnv1a64(String data) {
        long hash = 0xcbf29ce484222325L;
        for (byte b : data.getBytes(StandardCharsets.UTF_8)) {
            hash ^= (b & 0xff);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    /** 海明距离 = 两个 64 位指纹异或后 1 的个数。 */
    public int hammingDistance(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    /** 相似度换算：similarity = (64 - d) / 64 * 100，保留 2 位小数。 */
    public double similarityPercent(int hammingDistance) {
        int dist = Math.max(0, Math.min(64, hammingDistance));
        return BigDecimal.valueOf((64 - dist) * 100.0 / 64.0)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /**
     * LSH 分段分桶（4 段 × 16 位）：
     * bucket1=bits63..48，bucket2=bits47..32，bucket3=bits31..16，bucket4=bits15..0。
     */
    public int[] lshBuckets(long simhashVal) {
        return new int[]{
                (int) ((simhashVal >>> 48) & 0xFFFFL),
                (int) ((simhashVal >>> 32) & 0xFFFFL),
                (int) ((simhashVal >>> 16) & 0xFFFFL),
                (int) (simhashVal & 0xFFFFL)
        };
    }

    /** 64 位无符号指纹转 16 位小写十六进制字符串。 */
    public String toHex(long simhashVal) {
        return String.format("%016x", simhashVal);
    }
}
