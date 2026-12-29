package com.opsguard;

import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.config.OpsProperties;
import com.opsguard.common.exception.BizException;
import com.opsguard.rag.entity.KbKnowledgeChunk;
import com.opsguard.rag.mapper.KbKnowledgeChunkMapper;
import com.opsguard.rag.service.AnalysisOrchestratorService;
import com.opsguard.rag.service.HybridRagService;
import com.opsguard.rag.service.LlmStreamClient;
import com.opsguard.ticket.controller.TicketController;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * 同学 B 核心单元测试：混合检索 RAG（智能切片 / 内存向量余弦 / RRF 融合）、风险等级精准提取、RAG 依据流式兜底与工单状态机
 */
@ExtendWith(MockitoExtension.class)
class RagAndTicketUnitTest {

    @Mock
    private KbKnowledgeChunkMapper chunkMapper;

    @Mock
    private LlmStreamClient mockLlmClient;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeAll
    static void initMyBatisPlusTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new Configuration(), ""), KbKnowledgeChunk.class);
    }

    @Test
    void smartChunkingRespectsSentenceBoundariesAndOverlap() {
        HybridRagService rag = new HybridRagService(chunkMapper, mockLlmClient, new OpsProperties(), objectMapper);

        // 短文本不拆分
        List<String> single = rag.splitWithOverlap("华为交换机 STP 环路排查步骤。", 500, 80);
        assertEquals(1, single.size());

        // 长文本按句号边界拆分且覆盖尾部内容
        String sentence = "华为 S5735 交换机出现广播风暴时请先执行 display cpu-usage 检查控制面负载。";
        String longText = sentence.repeat(20);
        List<String> chunks = rag.splitWithOverlap(longText, 300, 60);
        assertTrue(chunks.size() >= 2, "长文档应被拆分为多个切片");
        assertTrue(chunks.get(0).endsWith("。"), "首切片应优先在中文句号边界切分");
        assertTrue(chunks.get(chunks.size() - 1).contains("display cpu-usage"), "尾切片不应丢失结尾内容");
    }

    @Test
    void cosineSimilarityHandlesNormalAndEdgeCases() {
        HybridRagService rag = new HybridRagService(chunkMapper, mockLlmClient, new OpsProperties(), objectMapper);
        assertEquals(1.0, rag.cosineSimilarity(new double[]{1, 2, 3}, new double[]{2, 4, 6}), 1e-6);
        assertEquals(0.0, rag.cosineSimilarity(new double[]{1, 0}, new double[]{0, 1}), 1e-6);
        assertEquals(-1.0, rag.cosineSimilarity(new double[]{1, 0}, new double[]{-1, 0}), 1e-6);
        assertEquals(0.0, rag.cosineSimilarity(new double[]{0, 0}, new double[]{1, 2}), 1e-6);
        assertEquals(0.0, rag.cosineSimilarity(new double[]{1, 2}, new double[]{1}), 1e-6);
    }

    @Test
    void hybridSearchCombinesBm25VectorCacheAndModelBoost() {
        KbKnowledgeChunk c1 = new KbKnowledgeChunk();
        c1.setId(101L);
        c1.setSourceTitle("通用安全基线");
        c1.setChunkTitle("等保 2.0 通用基线 · 片段#1");
        c1.setKnowledgeType("SECURITY_POLICY");
        c1.setDeviceModelTag(null);
        c1.setChunkContent("严格限制远程管理访问控制并关闭明文协议。");
        c1.setEmbeddingJson("[0.1, 0.9]");
        c1.setEnabled(1);

        KbKnowledgeChunk c2 = new KbKnowledgeChunk();
        c2.setId(102L);
        c2.setSourceTitle("华为 S5735 环路应急 SOP");
        c2.setChunkTitle("华为 S5735 环路应急 SOP · 片段#1");
        c2.setKnowledgeType("SOP");
        c2.setDeviceModelTag("HW-S5735-L24T4S");
        c2.setChunkContent("执行 display stp brief 与 display cpu-usage 定位二层广播风暴端口。");
        c2.setEmbeddingJson("[0.98, 0.02]");
        c2.setEnabled(1);

        // 启动加载内存向量缓存
        when(chunkMapper.selectList(any())).thenReturn(List.of(c1, c2));
        HybridRagService rag = new HybridRagService(chunkMapper, mockLlmClient, new OpsProperties(), objectMapper);
        assertEquals(2, rag.refreshVectorCache());

        // 模拟路 1 全文命中的排序是 [c1, c2]，路 2 向量查询更贴近 c2，同时 preferredModelCode 命中 c2
        when(chunkMapper.searchByFullText(anyString(), anyInt())).thenReturn(List.of(c1, c2));
        when(mockLlmClient.embed(anyString())).thenReturn(new double[]{0.99, 0.01});

        List<HybridRagService.RetrievedChunk> hits = rag.hybridSearch("S5735 广播风暴排查", "HW-S5735-L24T4S", 5);
        assertEquals(2, hits.size());
        assertEquals(102L, hits.get(0).getChunkId(), "向量相似度高且命中设备型号加权的切片应排第 1");
        assertEquals("HYBRID", hits.get(0).getRetrievalMode());
        assertEquals(1, hits.get(0).getVectorRank());
        assertEquals(2, hits.get(0).getBm25Rank());
        assertNotNull(hits.get(0).getCosineSim());
        assertTrue(hits.get(0).getCosineSim() > 0.99);
    }

    @Test
    void riskLevelAndSummaryExtractionAvoidsFalsePositives() {
        AnalysisOrchestratorService orchestrator = new AnalysisOrchestratorService(
                null, null, null, null, null, null, null,
                null, null, null, null, null, null, objectMapper, Runnable::run
        );

        // 回归测试：正文中出现“未造成严重后果”时，必须严格以标题行的 MEDIUM 为准，不得误判为 CRITICAL
        String mediumReport = """
                > **[RAG 检索增强演示模式]** 提示横幅

                ## 一、风险等级判定：MEDIUM

                ## 二、综合研判依据
                - 光模块接收功率轻微衰减，目前尚未造成严重业务中断，但建议在变更窗口更换跳线。

                ## 三、推荐运维处置方案
                1. 清洁光纤端面。
                """;

        assertEquals("MEDIUM", orchestrator.extractRiskLevel(mediumReport));
        String summary = orchestrator.extractRiskSummary(mediumReport);
        assertFalse(summary.contains("演示模式"), "风险摘要不应包含顶部横幅文案");
        assertTrue(summary.contains("光模块接收功率轻微衰减"));

        assertEquals("CRITICAL", orchestrator.extractRiskLevel("## 一、风险等级判定：CRITICAL\n发现 CVE-2023-20198"));
        assertEquals("HIGH", orchestrator.extractRiskLevel("## 一、风险等级判定：高危\n二层环路广播风暴"));
        assertEquals("LOW", orchestrator.extractRiskLevel("## 一、风险等级判定：LOW\n日常巡检无异常"));
    }

    @Test
    void llmClientDemoModeGroundsOutputInRetrievedKnowledge() throws Exception {
        OpsProperties props = new OpsProperties();
        props.getLlm().setApiKey("");
        LlmStreamClient client = new LlmStreamClient(props, objectMapper);
        assertFalse(client.isChatConfigured());

        List<String> streamed = new ArrayList<>();
        String full = client.streamChat(
                List.of(
                        Map.of("role", "system", "content", "输出必须包含 ## 一、风险等级判定："),
                        Map.of("role", "user", "content", """
                                【SimHash+LSH 查重结果】最高相似度：87.50%，最小海明距离：8
                                【识别设备台账】型号：思科 ISR 4331 (CISCO-ISR4331)
                                【安全知识库参考依据】
                                [1] 思科 ISR 4331 CVE-2023-20198 应急加固：立即执行 no ip http server 关闭 Web UI。
                                """)
                ),
                streamed::add
        );
        assertFalse(streamed.isEmpty());
        assertTrue(full.contains("风险等级判定：CRITICAL"));
        assertTrue(full.contains("no ip http server"));
        assertTrue(full.contains("87.50%"));
    }

    @Test
    void ticketStateMachineEnforcesValidTransitions() {
        assertDoesNotThrow(() -> TicketController.validateTransitionForAssign(0));
        assertDoesNotThrow(() -> TicketController.validateTransitionForAssign(1));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForAssign(2));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForAssign(3));

        assertDoesNotThrow(() -> TicketController.validateTransitionForHandle(1));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForHandle(0));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForHandle(2));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForHandle(3));

        assertDoesNotThrow(() -> TicketController.validateTransitionForVerify(2));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForVerify(0));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForVerify(1));
        assertThrows(BizException.class, () -> TicketController.validateTransitionForVerify(3));
    }
}
