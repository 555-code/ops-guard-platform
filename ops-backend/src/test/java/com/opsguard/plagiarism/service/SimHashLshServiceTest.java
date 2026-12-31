package com.opsguard.plagiarism.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.plagiarism.entity.OpsPlagiarismRecord;
import com.opsguard.plagiarism.entity.OpsSimhashIndex;
import com.opsguard.plagiarism.mapper.OpsPlagiarismRecordMapper;
import com.opsguard.plagiarism.mapper.OpsSimhashIndexMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 同学 C：SimHash+LSH 服务层召回、海明距离精算与落库逻辑单元测试（Mock Mapper，不依赖数据库）。
 */
class SimHashLshServiceTest {

    private final SimHashAlgorithm algorithm = new SimHashAlgorithm();
    private OpsSimhashIndexMapper simhashIndexMapper;
    private OpsPlagiarismRecordMapper plagiarismRecordMapper;
    private OpsDocumentMapper documentMapper;
    private SimHashLshService service;

    private static final String SIMILAR_TEXT = "故障时间 2026-10-18 综合楼南310机柜 华为 CloudEngine S5735-L24T4S 交换机 CPU 利用率持续升高至 96%，业务网段出现大面积丢包。通过 display stp brief 排查发现接入层两台交换机之间因新上线网线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：登录核心交换机执行 display cpu-usage 与 display stp brief 确认环路端口，在接入层交换机端口配置 stp edged-port enable 并 shutdown 临时降级，清理错误接线并恢复生成树。复盘结论：新员工误接网线是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。";
    private static final String NEAR_TEXT = "故障时间 2026-11-02 综合楼南310机柜 新华三 H3C S5560X-30C 交换机 CPU 利用率升高至 92%，办公网段出现明显丢包。通过 display stp brief 排查发现接入层两台交换机之间因临时跳线形成二层环路，生成树收敛异常并引发广播风暴。处置过程：登录核心交换机执行 display cpu-usage 与 display stp brief 定位环路端口，在接入层交换机端口配置 stp edged-port enable 并临时 shutdown，拆除错误跳线恢复生成树。复盘结论：临时跳线误接是根因，后续所有接入端口启用 BPDU 保护并纳入日常巡检。";
    private static final String UNRELATED_TEXT = "机房 UPS 不间断电源切换演练：市电中断后由电池供电，核心交换机与防火墙保持运行，记录电池电压与负载率，恢复市电后检查充电状态并修订断电应急预案。";

    @BeforeEach
    void setUp() {
        simhashIndexMapper = mock(OpsSimhashIndexMapper.class);
        plagiarismRecordMapper = mock(OpsPlagiarismRecordMapper.class);
        documentMapper = mock(OpsDocumentMapper.class);
        OpsProperties props = new OpsProperties();
        props.getPlagiarism().setTopK(2);
        props.getPlagiarism().setAlertHammingThreshold(12);
        service = new SimHashLshService(
                simhashIndexMapper, plagiarismRecordMapper, documentMapper,
                props, new ObjectMapper(), algorithm
        );
    }

    @Test
    void checkAndIndexRecallsCandidatesRanksByHammingDistanceAndPersistsIndex() {
        OpsDocument current = doc(10L, "当前文档", SIMILAR_TEXT);
        long nearHash = algorithm.simHash64(NEAR_TEXT);
        long unrelatedHash = algorithm.simHash64(UNRELATED_TEXT);

        OpsSimhashIndex idxNear = index(11L, nearHash);
        OpsSimhashIndex idxUnrelated = index(12L, unrelatedHash);
        when(simhashIndexMapper.selectList(any())).thenReturn(List.of(idxUnrelated, idxNear));
        when(documentMapper.selectBatchIds(any())).thenReturn(List.of(
                doc(11L, "相似历史文档", NEAR_TEXT),
                doc(12L, "无关文档", UNRELATED_TEXT)
        ));
        when(simhashIndexMapper.selectOne(any())).thenReturn(null);
        when(simhashIndexMapper.insert(any(OpsSimhashIndex.class))).thenAnswer(inv -> {
            ((OpsSimhashIndex) inv.getArgument(0)).setId(99L);
            return 1;
        });
        when(plagiarismRecordMapper.insert(any(OpsPlagiarismRecord.class))).thenAnswer(inv -> {
            OpsPlagiarismRecord r = inv.getArgument(0);
            r.setId(301L);
            return 1;
        });

        Map<String, Object> result = service.checkAndIndex(1001L, current);

        assertEquals(301L, result.get("recordId"));
        int expectedDist = algorithm.hammingDistance(algorithm.simHash64(SIMILAR_TEXT), nearHash);
        assertEquals(expectedDist, result.get("minHammingDistance"));
        assertEquals(expectedDist <= 12, (Boolean) result.get("isAlert"));
        assertEquals(2, result.get("candidateCount"));

        ArgumentCaptor<OpsPlagiarismRecord> recordCaptor = ArgumentCaptor.forClass(OpsPlagiarismRecord.class);
        verify(plagiarismRecordMapper).insert(recordCaptor.capture());
        OpsPlagiarismRecord saved = recordCaptor.getValue();
        assertEquals(1001L, saved.getTaskId());
        assertEquals(10L, saved.getDocId());
        assertEquals(16, saved.getSimhashHex().length());
        assertEquals(expectedDist, saved.getMinHammingDistance());
        assertTrue(saved.getMatchedDocsJson().contains("\"docId\":11"));

        ArgumentCaptor<OpsSimhashIndex> indexCaptor = ArgumentCaptor.forClass(OpsSimhashIndex.class);
        verify(simhashIndexMapper).insert(indexCaptor.capture());
        OpsSimhashIndex stored = indexCaptor.getValue();
        long currentHash = algorithm.simHash64(SIMILAR_TEXT);
        assertEquals(algorithm.toHex(currentHash), stored.getSimhashHex());
        assertEquals(new BigInteger(Long.toUnsignedString(currentHash)), stored.getSimhashVal());
        int[] buckets = algorithm.lshBuckets(currentHash);
        assertEquals(buckets[0], stored.getBucket1());
        assertEquals(buckets[1], stored.getBucket2());
        assertEquals(buckets[2], stored.getBucket3());
        assertEquals(buckets[3], stored.getBucket4());
    }

    @Test
    void checkAndIndexRejectsBlankDocument() {
        OpsDocument empty = doc(20L, "空文档", "   ");
        assertThrows(RuntimeException.class, () -> service.checkAndIndex(null, empty));
        verifyNoInteractions(simhashIndexMapper, plagiarismRecordMapper);
    }

    private OpsDocument doc(Long id, String title, String content) {
        OpsDocument d = new OpsDocument();
        d.setId(id);
        d.setTitle(title);
        d.setPlainContent(content);
        return d;
    }

    private OpsSimhashIndex index(Long docId, long hash) {
        OpsSimhashIndex idx = new OpsSimhashIndex();
        idx.setDocId(docId);
        idx.setSimhashVal(new BigInteger(Long.toUnsignedString(hash)));
        int[] buckets = algorithm.lshBuckets(hash);
        idx.setBucket1(buckets[0]);
        idx.setBucket2(buckets[1]);
        idx.setBucket3(buckets[2]);
        idx.setBucket4(buckets[3]);
        return idx;
    }
}
