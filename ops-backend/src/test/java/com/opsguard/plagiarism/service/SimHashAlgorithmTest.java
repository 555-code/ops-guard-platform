package com.opsguard.plagiarism.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 同学 C：64 位 SimHash + 4×16 LSH 算法单元测试（不依赖数据库）。
 */
class SimHashAlgorithmTest {

    private final SimHashAlgorithm algorithm = new SimHashAlgorithm();

    private static final String SEED_DOC_A = "故障时间 2026-10-18 21:30，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 96%，业务网段出现大面积丢包。通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：1. 登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；2. 在接入层交换机端口 GigabitEthernet0/0/12 配置 stp edged-port enable 并 shutdown 临时降级；3. 清理错误接线并恢复生成树，观察 CPU 回落至 18%；4. 补充接入端口环路检测配置 bpdu-protection 与 storm-control broadcast 阈值。复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。";
    private static final String SEED_DOC_B = "故障时间 2026-10-19 21:35，综合楼南310机柜A-U12 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 95%，业务网段出现大面积丢包。通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：1. 登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口；2. 在接入层交换机端口 GigabitEthernet0/0/13 配置 stp edged-port enable 并 shutdown 临时降级；3. 清理错误接线并恢复生成树，观察 CPU 回落至 19%；4. 补充接入端口环路检测配置 bpdu-protection 与 storm-control broadcast 阈值。复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。";
    private static final String OTHER_TOPIC = "机房UPS不间断电源切换演练：市电中断后由电池供电，核心交换机与防火墙保持运行，记录电池电压与负载率，恢复市电后检查充电状态并修订断电应急预案。";

    @Test
    void identicalTextProducesIdenticalFingerprint() {
        long h1 = algorithm.simHash64(SEED_DOC_A);
        long h2 = algorithm.simHash64(SEED_DOC_A);
        assertEquals(h1, h2);
        assertEquals(0, algorithm.hammingDistance(h1, h2));
        assertEquals(100.0, algorithm.similarityPercent(0));
        assertEquals(16, algorithm.toHex(h1).length());
    }

    @Test
    void nearlyIdenticalDocumentsHaveSmallHammingDistanceAndTriggerAlert() {
        long h1 = algorithm.simHash64(SEED_DOC_A);
        long h2 = algorithm.simHash64(SEED_DOC_B);
        int dist = algorithm.hammingDistance(h1, h2);
        double similarity = algorithm.similarityPercent(dist);
        assertTrue(dist <= 12, "相似运维文档海明距离应 <= 12，实际为 " + dist);
        assertTrue(similarity >= 81.25, "相似度应 >= 81.25%，实际为 " + similarity);
    }

    @Test
    void unrelatedDocumentsHaveLargeHammingDistance() {
        long h1 = algorithm.simHash64(SEED_DOC_A);
        long h2 = algorithm.simHash64(OTHER_TOPIC);
        int dist = algorithm.hammingDistance(h1, h2);
        assertTrue(dist > 12, "不相关文档不应触发查重预警，实际距离为 " + dist);
    }

    @Test
    void htmlAndMarkdownMarkupDoNotChangeFingerprint() {
        String plain = "核心交换机 S5735 端口广播风暴应急处置";
        String marked = "# 核心交换机\n\n**S5735** 端口 [广播风暴](http://example.com) 应急处置\n";
        String html = "<p>核心交换机&nbsp;S5735 端口广播风暴应急处置</p>";
        long plainHash = algorithm.simHash64(plain);
        assertEquals(plainHash, algorithm.simHash64(marked));
        assertEquals(plainHash, algorithm.simHash64(html));
    }

    @Test
    void stopwordsAreFilteredAndDeviceModelKept() {
        Map<String, Integer> tokens = algorithm.extractWeightedTokens("的 了 和 交换机 HW-S5735-L24T4S 广播风暴");
        assertFalse(tokens.containsKey("的"));
        assertFalse(tokens.containsKey("了"));
        assertFalse(tokens.containsKey("和"));
        assertTrue(tokens.containsKey("hw-s5735-l24t4s"), "设备型号编码应作为完整英文词元保留");
        assertTrue(tokens.keySet().stream().anyMatch(t -> t.contains("广播")));
    }

    @Test
    void emptyTextReturnsZeroFingerprint() {
        assertEquals(0L, algorithm.simHash64(null));
        assertEquals(0L, algorithm.simHash64("   "));
        assertEquals("0000000000000000", algorithm.toHex(0L));
    }

    @Test
    void similarityFormulaMatchesDesignDocument() {
        assertEquals(100.0, algorithm.similarityPercent(0));
        assertEquals(87.5, algorithm.similarityPercent(8));
        assertEquals(81.25, algorithm.similarityPercent(12));
        assertEquals(0.0, algorithm.similarityPercent(64));
        assertEquals(98.44, algorithm.similarityPercent(1));
    }

    @Test
    void lshBucketsSplit64BitsIntoFour16BitSegments() {
        long value = 0x123456789ABCDEF0L;
        int[] buckets = algorithm.lshBuckets(value);
        assertArrayEquals(new int[]{0x1234, 0x5678, 0x9ABC, 0xDEF0}, buckets);

        long negative = 0xFEDCBA9876543210L;
        int[] negativeBuckets = algorithm.lshBuckets(negative);
        assertArrayEquals(new int[]{0xFEDC, 0xBA98, 0x7654, 0x3210}, negativeBuckets);
        assertEquals("fedcba9876543210", algorithm.toHex(negative));
    }

    @Test
    void highBitSetHexIsUnsigned16Chars() {
        assertEquals("8000000000000000", algorithm.toHex(Long.MIN_VALUE));
        assertEquals("ffffffffffffffff", algorithm.toHex(-1L));
    }

    @Test
    void pigeonholePrincipleHoldsForSmallHammingDistance() {
        // 距离 <= 3 时，4 段 16 位桶中至少有一段完全相同
        long base = 0x0123456789ABCDEFL;
        for (int bit = 0; bit < 64; bit++) {
            long other = base ^ (1L << bit);
            int[] a = algorithm.lshBuckets(base);
            int[] b = algorithm.lshBuckets(other);
            boolean sameBucket = a[0] == b[0] || a[1] == b[1] || a[2] == b[2] || a[3] == b[3];
            assertTrue(sameBucket, "单比特差异必须至少命中一个 16 位桶");
        }
    }
}
