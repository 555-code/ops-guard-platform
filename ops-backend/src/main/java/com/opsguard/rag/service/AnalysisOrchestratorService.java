package com.opsguard.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.asset.entity.OpsAsset;
import com.opsguard.asset.mapper.OpsAssetMapper;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.storage.FileStorageService;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.doc.service.DocumentParserService;
import com.opsguard.plagiarism.entity.OpsPlagiarismRecord;
import com.opsguard.plagiarism.mapper.OpsPlagiarismRecordMapper;
import com.opsguard.plagiarism.service.SimHashLshService;
import com.opsguard.rag.entity.OpsAgentMessage;
import com.opsguard.rag.entity.OpsAgentSession;
import com.opsguard.rag.entity.OpsAnalysisTask;
import com.opsguard.rag.mapper.OpsAgentMessageMapper;
import com.opsguard.rag.mapper.OpsAgentSessionMapper;
import com.opsguard.rag.mapper.OpsAnalysisTaskMapper;
import com.opsguard.vision.entity.OpsImageRecognition;
import com.opsguard.vision.mapper.OpsImageRecognitionMapper;
import com.opsguard.vision.service.VisionClientService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * 同学 B 核心编排服务：串联阶段一（查重 || 图像分类并行）与阶段二（三源汇聚 -> RAG SSE 流式研判 & 多轮追问）
 */
@Slf4j
@Service
public class AnalysisOrchestratorService {

    private final OpsDocumentMapper documentMapper;
    private final OpsAnalysisTaskMapper taskMapper;
    private final OpsPlagiarismRecordMapper plagiarismMapper;
    private final OpsImageRecognitionMapper recognitionMapper;
    private final OpsAssetMapper assetMapper;
    private final OpsAgentSessionMapper sessionMapper;
    private final OpsAgentMessageMapper messageMapper;
    private final FileStorageService fileStorageService;
    private final DocumentParserService parserService;
    private final SimHashLshService simHashLshService;
    private final VisionClientService visionClientService;
    private final HybridRagService hybridRagService;
    private final LlmStreamClient llmStreamClient;
    private final ObjectMapper objectMapper;
    private final Executor analysisExecutor;

    public AnalysisOrchestratorService(
            OpsDocumentMapper documentMapper,
            OpsAnalysisTaskMapper taskMapper,
            OpsPlagiarismRecordMapper plagiarismMapper,
            OpsImageRecognitionMapper recognitionMapper,
            OpsAssetMapper assetMapper,
            OpsAgentSessionMapper sessionMapper,
            OpsAgentMessageMapper messageMapper,
            FileStorageService fileStorageService,
            DocumentParserService parserService,
            SimHashLshService simHashLshService,
            VisionClientService visionClientService,
            HybridRagService hybridRagService,
            LlmStreamClient llmStreamClient,
            ObjectMapper objectMapper,
            @Qualifier("analysisExecutor") Executor analysisExecutor
    ) {
        this.documentMapper = documentMapper;
        this.taskMapper = taskMapper;
        this.plagiarismMapper = plagiarismMapper;
        this.recognitionMapper = recognitionMapper;
        this.assetMapper = assetMapper;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.fileStorageService = fileStorageService;
        this.parserService = parserService;
        this.simHashLshService = simHashLshService;
        this.visionClientService = visionClientService;
        this.hybridRagService = hybridRagService;
        this.llmStreamClient = llmStreamClient;
        this.objectMapper = objectMapper;
        this.analysisExecutor = analysisExecutor;
    }

    /**
     * 阶段一：保存运维文档与设备图片，并行执行「SimHash+LSH 查重」与「PyTorch 细粒度设备识别」
     */
    public Map<String, Object> submitStageOne(
            Long userId,
            String title,
            Long categoryId,
            MultipartFile docFile,
            String manualContent,
            MultipartFile deviceImage
    ) {
        String plainContent;
        String sourceType;
        String fileName = null;
        String fileType = null;
        String filePath = null;

        if (docFile != null && !docFile.isEmpty()) {
            plainContent = parserService.extractPlainText(docFile);
            filePath = fileStorageService.saveDocument(docFile);
            fileName = docFile.getOriginalFilename();
            fileType = fileStorageService.extractExtension(fileName);
            sourceType = "UPLOAD";
        } else if (manualContent != null && !manualContent.isBlank()) {
            plainContent = parserService.normalizeText(manualContent);
            sourceType = "MANUAL";
        } else {
            throw new BizException("请上传运维文档文件或在线录入巡检正文");
        }

        // 1. 保存运维文档草稿
        OpsDocument doc = new OpsDocument();
        doc.setTitle(title.trim());
        doc.setCategoryId(categoryId != null ? categoryId : 1L);
        doc.setSourceType(sourceType);
        doc.setFileName(fileName);
        doc.setFileType(fileType);
        doc.setFilePath(filePath);
        doc.setPlainContent(plainContent);
        doc.setWordCount(plainContent.length());
        doc.setAuditStatus(0);
        doc.setSyncedToKb(0);
        doc.setCreatorId(userId);
        documentMapper.insert(doc);

        // 2. 创建联合分析主任务
        OpsAnalysisTask task = new OpsAnalysisTask();
        task.setDocId(doc.getId());
        task.setCreatorId(userId);
        task.setPlagiarismStatus("PENDING");
        task.setVisionStatus(deviceImage != null && !deviceImage.isEmpty() ? "PENDING" : "SKIPPED");
        task.setAgentStatus("PENDING");
        taskMapper.insert(task);

        // 3. CompletableFuture 并行执行：同学 C 查重 + 同学 A 细粒度图像识别
        CompletableFuture<Map<String, Object>> plagiarismFuture = CompletableFuture.supplyAsync(
                () -> simHashLshService.checkAndIndex(task.getId(), doc),
                analysisExecutor
        );

        CompletableFuture<Map<String, Object>> visionFuture = (deviceImage != null && !deviceImage.isEmpty())
                ? CompletableFuture.supplyAsync(
                        () -> visionClientService.recognizeAndLinkAsset(task.getId(), doc.getId(), deviceImage),
                        analysisExecutor
                )
                : CompletableFuture.completedFuture(null);

        CompletableFuture.allOf(plagiarismFuture, visionFuture).join();

        Map<String, Object> plagResult = plagiarismFuture.join();
        Map<String, Object> visionResult = visionFuture.join();

        task.setPlagiarismStatus("SUCCESS");
        if (visionResult != null) {
            task.setVisionStatus(String.valueOf(visionResult.getOrDefault("status", "SUCCESS")));
        }
        taskMapper.updateById(task);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("taskId", task.getId());
        resp.put("docId", doc.getId());
        resp.put("title", doc.getTitle());
        resp.put("wordCount", doc.getWordCount());
        resp.put("plagiarism", plagResult);
        resp.put("vision", visionResult);
        return resp;
    }

    /**
     * 阶段二：汇聚 [文档正文 + Top-K相似文档 + 确认后的设备台账 + 混合检索安全知识库] -> SSE 流式研判
     */
    public SseEmitter streamStageTwoAnalysis(Long taskId, Long userId) {
        OpsAnalysisTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(404, "联合分析任务不存在");
        }
        OpsDocument doc = documentMapper.selectById(task.getDocId());
        OpsPlagiarismRecord plag = plagiarismMapper.selectOne(
                new LambdaQueryWrapper<OpsPlagiarismRecord>().eq(OpsPlagiarismRecord::getTaskId, taskId).last("LIMIT 1")
        );
        OpsImageRecognition vision = recognitionMapper.selectOne(
                new LambdaQueryWrapper<OpsImageRecognition>().eq(OpsImageRecognition::getTaskId, taskId).last("LIMIT 1")
        );
        OpsAsset asset = (vision != null && vision.getMatchedAssetId() != null)
                ? assetMapper.selectById(vision.getMatchedAssetId())
                : null;

        SseEmitter emitter = new SseEmitter(120_000L);
        analysisExecutor.execute(() -> {
            try {
                task.setAgentStatus("STREAMING");
                taskMapper.updateById(task);

                // 1. 混合检索运维安全知识库
                String modelCode = vision != null ? vision.getFinalModelCode() : null;
                String retrievalQuery = (modelCode != null ? modelCode + " " : "")
                        + (doc != null ? doc.getTitle() + " " + truncate(doc.getPlainContent(), 300) : "");
                List<HybridRagService.RetrievedChunk> refs = hybridRagService.hybridSearch(retrievalQuery, modelCode, 5);

                // 2. 创建研判会话记录
                OpsAgentSession session = new OpsAgentSession();
                session.setSessionType("ANALYSIS");
                session.setTaskId(taskId);
                session.setUserId(userId);
                session.setSessionTitle("风险研判 · " + (doc != null ? doc.getTitle() : "任务#" + taskId));
                session.setCitedChunksJson(toJsonQuietly(refs));
                sessionMapper.insert(session);

                // 先发送 meta 事件（前端立刻展示引用出处条）
                emitter.send(SseEmitter.event().name("meta").data(Map.of(
                        "sessionId", session.getId(),
                        "references", refs
                )));

                // 3. 拼装三源汇聚 Prompt 并流式调用大模型
                List<Map<String, String>> promptMessages = buildAnalysisPrompt(doc, plag, vision, asset, refs);
                String fullAnswer = llmStreamClient.streamChat(promptMessages, delta -> {
                    try {
                        emitter.send(SseEmitter.event().name("delta").data(Map.of("content", delta)));
                    } catch (Exception ignored) {
                        // 客户端断开连接时静默结束推流
                    }
                });

                // 4. 提取结构化风险等级并落库
                String riskLevel = extractRiskLevel(fullAnswer);
                String riskSummary = truncate(fullAnswer.replaceAll("[#*`>\\n]+", " ").trim(), 180);

                session.setRiskLevel(riskLevel);
                session.setRiskSummary(riskSummary);
                session.setDisposalPlan(fullAnswer);
                sessionMapper.updateById(session);

                OpsAgentMessage assistantMsg = new OpsAgentMessage();
                assistantMsg.setSessionId(session.getId());
                assistantMsg.setRole("ASSISTANT");
                assistantMsg.setContent(fullAnswer);
                assistantMsg.setCitedChunksJson(toJsonQuietly(refs));
                messageMapper.insert(assistantMsg);

                task.setAgentStatus("SUCCESS");
                task.setOverallRisk(riskLevel);
                taskMapper.updateById(task);

                emitter.send(SseEmitter.event().name("done").data(Map.of(
                        "sessionId", session.getId(),
                        "riskLevel", riskLevel,
                        "riskSummary", riskSummary
                )));
                emitter.complete();
            } catch (Exception ex) {
                log.error("阶段二 RAG 流式研判异常", ex);
                task.setAgentStatus("FAILED");
                taskMapper.updateById(task);
                try {
                    emitter.send(SseEmitter.event().name("error").data(Map.of("message", ex.getMessage())));
                } catch (Exception ignored) {
                }
                emitter.completeWithError(ex);
            }
        });
        return emitter;
    }

    /**
     * 多轮追问（传入 sessionId）或独立安全知识库问答（sessionId 为空自动新建 KB_QA 会话）
     */
    public SseEmitter streamChat(Long sessionId, String question, Long userId) {
        if (question == null || question.isBlank()) {
            throw new BizException("提问内容不能为空");
        }
        SseEmitter emitter = new SseEmitter(120_000L);
        analysisExecutor.execute(() -> {
            try {
                OpsAgentSession session;
                if (sessionId != null) {
                    session = sessionMapper.selectById(sessionId);
                    if (session == null) {
                        throw new BizException(404, "对话会话不存在");
                    }
                } else {
                    session = new OpsAgentSession();
                    session.setSessionType("KB_QA");
                    session.setUserId(userId);
                    session.setSessionTitle(truncate(question.trim(), 40));
                    sessionMapper.insert(session);
                }

                // 保存本轮用户问题
                OpsAgentMessage userMsg = new OpsAgentMessage();
                userMsg.setSessionId(session.getId());
                userMsg.setRole("USER");
                userMsg.setContent(question.trim());
                messageMapper.insert(userMsg);

                // 混合检索安全知识库
                List<HybridRagService.RetrievedChunk> refs = hybridRagService.hybridSearch(question, null, 5);
                emitter.send(SseEmitter.event().name("meta").data(Map.of(
                        "sessionId", session.getId(),
                        "references", refs
                )));

                // 读取最近 6 条上下文消息
                List<OpsAgentMessage> history = messageMapper.selectList(
                        new LambdaQueryWrapper<OpsAgentMessage>()
                                .eq(OpsAgentMessage::getSessionId, session.getId())
                                .orderByDesc(OpsAgentMessage::getId)
                                .last("LIMIT 6")
                );
                Collections.reverse(history);

                List<Map<String, String>> messages = new ArrayList<>();
                messages.add(Map.of("role", "system", "content", buildKbSystemPrompt(refs)));
                for (OpsAgentMessage m : history) {
                    messages.add(Map.of(
                            "role", "ASSISTANT".equalsIgnoreCase(m.getRole()) ? "assistant" : "user",
                            "content", m.getContent()
                    ));
                }

                String answer = llmStreamClient.streamChat(messages, delta -> {
                    try {
                        emitter.send(SseEmitter.event().name("delta").data(Map.of("content", delta)));
                    } catch (Exception ignored) {
                    }
                });

                OpsAgentMessage assistantMsg = new OpsAgentMessage();
                assistantMsg.setSessionId(session.getId());
                assistantMsg.setRole("ASSISTANT");
                assistantMsg.setContent(answer);
                assistantMsg.setCitedChunksJson(toJsonQuietly(refs));
                messageMapper.insert(assistantMsg);

                emitter.send(SseEmitter.event().name("done").data(Map.of("sessionId", session.getId())));
                emitter.complete();
            } catch (Exception ex) {
                log.error("智能体多轮问答异常", ex);
                try {
                    emitter.send(SseEmitter.event().name("error").data(Map.of("message", ex.getMessage())));
                } catch (Exception ignored) {
                }
                emitter.completeWithError(ex);
            }
        });
        return emitter;
    }

    private List<Map<String, String>> buildAnalysisPrompt(
            OpsDocument doc,
            OpsPlagiarismRecord plag,
            OpsImageRecognition vision,
            OpsAsset asset,
            List<HybridRagService.RetrievedChunk> refs
    ) {
        String systemPrompt = """
                你是企业网络与信息安全资深运维研判智能体（OpsGuard Agent）。
                请严格结合以下三类证据输出结构化 Markdown 研判报告：
                1. 【文档查重与历史相似故障】
                2. 【细粒度视觉识别设备型号与资产台账】
                3. 【安全知识库检索依据】

                输出格式必须包含：
                ## 一、风险等级判定：（仅限 LOW / MEDIUM / HIGH / CRITICAL 之一）
                ## 二、综合研判依据
                ## 三、推荐运维处置方案（分步骤给出可执行核查要点或命令）
                """;

        StringBuilder userContent = new StringBuilder();
        if (doc != null) {
            userContent.append("【当前提交文档】标题：").append(doc.getTitle()).append("\n")
                    .append("正文摘录：\n").append(truncate(doc.getPlainContent(), 1500)).append("\n\n");
        }
        if (plag != null) {
            userContent.append("【SimHash+LSH 查重结果】最高相似度：").append(plag.getMaxSimilarity())
                    .append("%，最小海明距离：").append(plag.getMinHammingDistance())
                    .append("，相似历史文档明细：").append(truncate(plag.getMatchedDocsJson(), 800)).append("\n\n");
        }
        if (asset != null) {
            userContent.append("【识别设备台账】型号：").append(asset.getModelName())
                    .append(" (").append(asset.getModelCode()).append(")，位置：").append(asset.getLocation())
                    .append("，固件：").append(asset.getFirmwareVersion())
                    .append("，已知高危风险：").append(asset.getKnownRisks())
                    .append("，常规SOP：").append(asset.getSopSummary()).append("\n\n");
        } else if (vision != null && vision.getFinalModelCode() != null) {
            userContent.append("【识别设备型号】").append(vision.getFinalModelCode()).append("\n\n");
        }

        userContent.append("【安全知识库参考依据】\n");
        if (refs.isEmpty()) {
            userContent.append("（当前知识库暂无匹配切片，请基于通用网络与安全运维最佳实践研判）\n");
        } else {
            for (int i = 0; i < refs.size(); i++) {
                HybridRagService.RetrievedChunk r = refs.get(i);
                userContent.append("[").append(i + 1).append("] ").append(r.getTitle()).append("：")
                        .append(r.getContent()).append("\n");
            }
        }

        return List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userContent.toString())
        );
    }

    private String buildKbSystemPrompt(List<HybridRagService.RetrievedChunk> refs) {
        StringBuilder sb = new StringBuilder("你是 OpsGuard 网络安全与运维知识库智能助手。回答请准确、简洁、可操作，并优先依据以下检索到的内部知识片段作答：\n");
        for (int i = 0; i < refs.size(); i++) {
            sb.append("[").append(i + 1).append("] ").append(refs.get(i).getTitle())
                    .append("：").append(refs.get(i).getContent()).append("\n");
        }
        return sb.toString();
    }

    private String extractRiskLevel(String text) {
        if (text == null) {
            return "MEDIUM";
        }
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.contains("CRITICAL") || text.contains("严重")) {
            return "CRITICAL";
        }
        if (upper.contains("HIGH") || text.contains("高危")) {
            return "HIGH";
        }
        if (upper.contains("LOW") || text.contains("低危")) {
            return "LOW";
        }
        return "MEDIUM";
    }

    private String truncate(String str, int maxLen) {
        if (str == null) {
            return "";
        }
        return str.length() <= maxLen ? str : str.substring(0, maxLen) + "...";
    }

    private String toJsonQuietly(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "[]";
        }
    }
}
