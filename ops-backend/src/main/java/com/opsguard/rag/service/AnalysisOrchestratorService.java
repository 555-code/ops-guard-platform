package com.opsguard.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.asset.entity.OpsAsset;
import com.opsguard.asset.mapper.OpsAssetMapper;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.security.LoginUser;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 同学 B 核心编排服务：
 * 1) 阶段一：CompletableFuture 并行执行「SimHash+LSH 查重」与「PyTorch 细粒度设备识别」
 * 2) 阶段二：三源上下文汇聚 -> 混合检索安全知识库 -> SSE 流式研判与结构化风险提取
 * 3) 多轮追问（延续原任务上下文）与独立安全知识库问答 + 历史分析任务回溯
 */
@Slf4j
@Service
public class AnalysisOrchestratorService {

    private static final Pattern HEADING_RISK_PATTERN = Pattern.compile(
            "风险等级判定[：:\\s*`]*?(CRITICAL|HIGH|MEDIUM|LOW|严重|高危|中危|低危)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SECTION_TWO_PATTERN = Pattern.compile(
            "##\\s*二[、.．\\s]*综合研判依据\\s*([\\s\\S]*?)(?=##\\s*三|$)"
    );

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
        if (title == null || title.isBlank()) {
            throw new BizException(400, "请填写文档或巡检记录标题");
        }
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
            throw new BizException(400, "请上传运维文档文件或在线录入巡检正文");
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

    /** 查询最近联合分析任务历史（工程师看本人，主管/管理员看全部） */
    public List<Map<String, Object>> listRecentTasks(LoginUser user, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        boolean isManager = isManager(user);
        List<OpsAnalysisTask> tasks = taskMapper.selectList(
                new LambdaQueryWrapper<OpsAnalysisTask>()
                        .eq(!isManager, OpsAnalysisTask::getCreatorId, user.getUserId())
                        .orderByDesc(OpsAnalysisTask::getId)
                        .last("LIMIT " + safeLimit)
        );
        if (tasks.isEmpty()) {
            return List.of();
        }
        Set<Long> docIds = new HashSet<>();
        Set<Long> taskIds = new HashSet<>();
        for (OpsAnalysisTask t : tasks) {
            docIds.add(t.getDocId());
            taskIds.add(t.getId());
        }
        Map<Long, OpsDocument> docMap = new HashMap<>();
        for (OpsDocument d : documentMapper.selectBatchIds(docIds)) {
            docMap.put(d.getId(), d);
        }
        Map<Long, OpsPlagiarismRecord> plagMap = new HashMap<>();
        for (OpsPlagiarismRecord p : plagiarismMapper.selectList(
                new LambdaQueryWrapper<OpsPlagiarismRecord>().in(OpsPlagiarismRecord::getTaskId, taskIds))) {
            plagMap.putIfAbsent(p.getTaskId(), p);
        }
        Map<Long, OpsImageRecognition> visionMap = new HashMap<>();
        for (OpsImageRecognition v : recognitionMapper.selectList(
                new LambdaQueryWrapper<OpsImageRecognition>().in(OpsImageRecognition::getTaskId, taskIds))) {
            visionMap.putIfAbsent(v.getTaskId(), v);
        }
        Map<Long, OpsAgentSession> sessionMap = new HashMap<>();
        for (OpsAgentSession s : sessionMapper.selectList(
                new LambdaQueryWrapper<OpsAgentSession>()
                        .in(OpsAgentSession::getTaskId, taskIds)
                        .orderByDesc(OpsAgentSession::getId))) {
            sessionMap.putIfAbsent(s.getTaskId(), s);
        }

        List<Map<String, Object>> list = new ArrayList<>();
        for (OpsAnalysisTask t : tasks) {
            OpsDocument d = docMap.get(t.getDocId());
            OpsPlagiarismRecord p = plagMap.get(t.getId());
            OpsImageRecognition v = visionMap.get(t.getId());
            OpsAgentSession s = sessionMap.get(t.getId());

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("taskId", t.getId());
            item.put("docId", t.getDocId());
            item.put("title", d != null ? d.getTitle() : "任务#" + t.getId());
            item.put("overallRisk", t.getOverallRisk());
            item.put("agentStatus", t.getAgentStatus());
            item.put("visionStatus", t.getVisionStatus());
            item.put("finalModelCode", v != null ? v.getFinalModelCode() : null);
            item.put("maxSimilarity", p != null ? p.getMaxSimilarity() : null);
            item.put("isAlert", p != null && Integer.valueOf(1).equals(p.getIsDuplicateAlert()));
            item.put("sessionId", s != null ? s.getId() : null);
            item.put("createdAt", t.getCreatedAt());
            list.add(item);
        }
        return list;
    }

    /** 回溯单个分析任务完整快照（恢复工作台阶段一结果、阶段二研判与多轮追问记录） */
    public Map<String, Object> getTaskDetail(Long taskId, LoginUser user) {
        OpsAnalysisTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(404, "联合分析任务不存在");
        }
        if (!isManager(user) && !Objects.equals(task.getCreatorId(), user.getUserId())) {
            throw new BizException(403, "无权查看他人的分析任务");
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
        OpsAgentSession session = sessionMapper.selectOne(
                new LambdaQueryWrapper<OpsAgentSession>()
                        .eq(OpsAgentSession::getTaskId, taskId)
                        .orderByDesc(OpsAgentSession::getId)
                        .last("LIMIT 1")
        );
        List<OpsAgentMessage> messages = session == null
                ? List.of()
                : messageMapper.selectList(
                        new LambdaQueryWrapper<OpsAgentMessage>()
                                .eq(OpsAgentMessage::getSessionId, session.getId())
                                .orderByAsc(OpsAgentMessage::getId)
                );

        Map<String, Object> plagView = null;
        if (plag != null) {
            plagView = new LinkedHashMap<>();
            plagView.put("recordId", plag.getId());
            plagView.put("simhashHex", plag.getSimhashHex());
            plagView.put("maxSimilarity", plag.getMaxSimilarity());
            plagView.put("minHammingDistance", plag.getMinHammingDistance());
            plagView.put("isAlert", Integer.valueOf(1).equals(plag.getIsDuplicateAlert()));
            plagView.put("matchedDocs", parseJsonListQuietly(plag.getMatchedDocsJson()));
        }

        Map<String, Object> visionView = null;
        if (vision != null) {
            visionView = new LinkedHashMap<>();
            visionView.put("recognitionId", vision.getId());
            visionView.put("imageUrl", vision.getImagePath());
            visionView.put("status", vision.getStatus());
            visionView.put("predictedModelCode", vision.getPredictedModelCode());
            visionView.put("predictedModelName", vision.getPredictedModelName());
            visionView.put("finalModelCode", vision.getFinalModelCode());
            visionView.put("confidence", vision.getConfidence());
            visionView.put("needManualConfirm",
                    "LOW_CONFIDENCE".equals(vision.getStatus()) || "DEGRADED".equals(vision.getStatus()));
            visionView.put("topK", parseJsonListQuietly(vision.getTopKJson()));
            visionView.put("matchedAsset", asset);
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("taskId", task.getId());
        resp.put("docId", task.getDocId());
        resp.put("title", doc != null ? doc.getTitle() : "任务#" + task.getId());
        resp.put("wordCount", doc != null ? doc.getWordCount() : 0);
        resp.put("plagiarism", plagView);
        resp.put("vision", visionView);
        resp.put("session", session);
        resp.put("messages", messages);
        return resp;
    }

    /**
     * 阶段二：汇聚 [文档正文 + Top-K相似文档 + 确认后的设备台账 + 混合检索安全知识库] -> SSE 流式研判
     */
    public SseEmitter streamStageTwoAnalysis(Long taskId, LoginUser user) {
        OpsAnalysisTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(404, "联合分析任务不存在");
        }
        if (!isManager(user) && !Objects.equals(task.getCreatorId(), user.getUserId())) {
            throw new BizException(403, "无权对他人任务发起研判");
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
        Long userId = user.getUserId();
        analysisExecutor.execute(() -> {
            try {
                task.setAgentStatus("STREAMING");
                taskMapper.updateById(task);

                // 1. 混合检索运维安全知识库
                String modelCode = vision != null ? vision.getFinalModelCode() : null;
                String retrievalQuery = (modelCode != null ? modelCode + " " : "")
                        + (doc != null ? doc.getTitle() + " " + truncate(doc.getPlainContent(), 260) : "");
                List<HybridRagService.RetrievedChunk> refs = hybridRagService.hybridSearch(retrievalQuery, modelCode, 5);
                String retrievalMode = refs.isEmpty() ? "NONE" : refs.get(0).getRetrievalMode();

                // 2. 创建研判会话记录
                OpsAgentSession session = new OpsAgentSession();
                session.setSessionType("ANALYSIS");
                session.setTaskId(taskId);
                session.setUserId(userId);
                session.setSessionTitle("风险研判 · " + (doc != null ? doc.getTitle() : "任务#" + taskId));
                session.setCitedChunksJson(toJsonQuietly(refs));
                sessionMapper.insert(session);

                // 先发送 meta 事件（前端立刻展示引用出处条与检索模式）
                Map<String, Object> metaPayload = new LinkedHashMap<>();
                metaPayload.put("sessionId", session.getId());
                metaPayload.put("references", refs);
                metaPayload.put("retrievalMode", retrievalMode);
                metaPayload.put("engineMode", llmStreamClient.isChatConfigured() ? "LIVE_LLM" : "RAG_GROUNDED_DEMO");
                emitter.send(SseEmitter.event().name("meta").data(metaPayload));

                // 3. 拼装三源汇聚 Prompt 并流式调用大模型
                List<Map<String, String>> promptMessages = buildAnalysisPrompt(doc, plag, vision, asset, refs);
                String fullAnswer = llmStreamClient.streamChat(promptMessages, delta -> {
                    try {
                        emitter.send(SseEmitter.event().name("delta").data(Map.of("content", delta)));
                    } catch (Exception ignored) {
                        // 客户端断开连接时静默结束推流
                    }
                });

                // 4. 精准提取结构化风险等级与核心摘要并落库
                String riskLevel = extractRiskLevel(fullAnswer);
                String riskSummary = extractRiskSummary(fullAnswer);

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
                    emitter.send(SseEmitter.event().name("error").data(Map.of("message", ex.getMessage() == null ? "研判流中断" : ex.getMessage())));
                } catch (Exception ignored) {
                } finally {
                    emitter.complete();
                }
            }
        });
        return emitter;
    }

    /**
     * 多轮追问（传入 sessionId）或独立安全知识库问答（sessionId 为空自动新建 KB_QA 会话）
     */
    public SseEmitter streamChat(Long sessionId, String question, String deviceModelTag, LoginUser user) {
        if (question == null || question.isBlank()) {
            throw new BizException(400, "提问内容不能为空");
        }
        OpsAgentSession existingSession = null;
        if (sessionId != null) {
            existingSession = sessionMapper.selectById(sessionId);
            if (existingSession == null) {
                throw new BizException(404, "对话会话不存在");
            }
            if (!isManager(user) && !Objects.equals(existingSession.getUserId(), user.getUserId())) {
                throw new BizException(403, "无权访问该对话会话");
            }
        }

        final OpsAgentSession verifiedSession = existingSession;
        final Long userId = user.getUserId();
        SseEmitter emitter = new SseEmitter(120_000L);

        analysisExecutor.execute(() -> {
            try {
                OpsAgentSession session = verifiedSession;
                if (session == null) {
                    session = new OpsAgentSession();
                    session.setSessionType("KB_QA");
                    session.setUserId(userId);
                    session.setSessionTitle(truncate(question.trim(), 40));
                    sessionMapper.insert(session);
                }

                // 若为研判会话的追问，自动带入原任务识别出的设备型号与风险摘要上下文
                String preferredModel = (deviceModelTag != null && !deviceModelTag.isBlank()) ? deviceModelTag.trim() : null;
                String analysisContext = null;
                if ("ANALYSIS".equalsIgnoreCase(session.getSessionType()) && session.getTaskId() != null) {
                    OpsImageRecognition vision = recognitionMapper.selectOne(
                            new LambdaQueryWrapper<OpsImageRecognition>()
                                    .eq(OpsImageRecognition::getTaskId, session.getTaskId())
                                    .last("LIMIT 1")
                    );
                    if (preferredModel == null && vision != null) {
                        preferredModel = vision.getFinalModelCode();
                    }
                    analysisContext = "当前追问关联联合分析任务 #" + session.getTaskId()
                            + (preferredModel != null ? "（设备型号：" + preferredModel + "）" : "")
                            + (session.getRiskLevel() != null ? "，前期判定风险等级：" + session.getRiskLevel() : "")
                            + (session.getRiskSummary() != null ? "，摘要：" + session.getRiskSummary() : "");
                }

                // 保存本轮用户问题
                OpsAgentMessage userMsg = new OpsAgentMessage();
                userMsg.setSessionId(session.getId());
                userMsg.setRole("USER");
                userMsg.setContent(question.trim());
                messageMapper.insert(userMsg);

                // 混合检索安全知识库
                String searchQuery = (preferredModel != null ? preferredModel + " " : "") + question.trim();
                List<HybridRagService.RetrievedChunk> refs = hybridRagService.hybridSearch(searchQuery, preferredModel, 5);
                String retrievalMode = refs.isEmpty() ? "NONE" : refs.get(0).getRetrievalMode();

                Map<String, Object> metaPayload = new LinkedHashMap<>();
                metaPayload.put("sessionId", session.getId());
                metaPayload.put("references", refs);
                metaPayload.put("retrievalMode", retrievalMode);
                metaPayload.put("engineMode", llmStreamClient.isChatConfigured() ? "LIVE_LLM" : "RAG_GROUNDED_DEMO");
                emitter.send(SseEmitter.event().name("meta").data(metaPayload));

                // 读取最近 6 条上下文消息
                List<OpsAgentMessage> history = messageMapper.selectList(
                        new LambdaQueryWrapper<OpsAgentMessage>()
                                .eq(OpsAgentMessage::getSessionId, session.getId())
                                .orderByDesc(OpsAgentMessage::getId)
                                .last("LIMIT 6")
                );
                Collections.reverse(history);

                List<Map<String, String>> messages = new ArrayList<>();
                messages.add(Map.of("role", "system", "content", buildKbSystemPrompt(refs, analysisContext)));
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
                    emitter.send(SseEmitter.event().name("error").data(Map.of("message", ex.getMessage() == null ? "问答连接中断" : ex.getMessage())));
                } catch (Exception ignored) {
                } finally {
                    emitter.complete();
                }
            }
        });
        return emitter;
    }

    /** 删除本人（或管理员删除指定）会话及其全部消息 */
    @Transactional(rollbackFor = Exception.class)
    public void deleteSession(Long sessionId, LoginUser user) {
        OpsAgentSession session = sessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BizException(404, "对话会话不存在");
        }
        if (!isManager(user) && !Objects.equals(session.getUserId(), user.getUserId())) {
            throw new BizException(403, "无权删除该对话会话");
        }
        messageMapper.delete(new LambdaQueryWrapper<OpsAgentMessage>().eq(OpsAgentMessage::getSessionId, sessionId));
        sessionMapper.deleteById(sessionId);
    }

    /** 校验会话读取权限后返回消息列表 */
    public List<OpsAgentMessage> getSessionMessages(Long sessionId, LoginUser user) {
        OpsAgentSession session = sessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BizException(404, "对话会话不存在");
        }
        if (!isManager(user) && !Objects.equals(session.getUserId(), user.getUserId())) {
            throw new BizException(403, "无权查看该会话内容");
        }
        return messageMapper.selectList(
                new LambdaQueryWrapper<OpsAgentMessage>()
                        .eq(OpsAgentMessage::getSessionId, sessionId)
                        .orderByAsc(OpsAgentMessage::getId)
        );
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
                请严格结合以下三类证据输出结构化 Markdown 研判报告，严禁编造不存在的台账信息或 CVE 编号：
                1. 【文档查重与历史相似故障】
                2. 【细粒度视觉识别设备型号与资产台账】
                3. 【安全知识库检索依据】

                输出格式必须严格包含以下三节标题：
                ## 一、风险等级判定：（仅限 LOW / MEDIUM / HIGH / CRITICAL 之一）
                ## 二、综合研判依据
                ## 三、推荐运维处置方案（分步骤给出可执行只读核查命令、止损与加固步骤）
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

    private String buildKbSystemPrompt(List<HybridRagService.RetrievedChunk> refs, String analysisContext) {
        StringBuilder sb = new StringBuilder("你是 OpsGuard 网络安全与运维知识库智能助手。回答请准确、简洁、可操作，优先使用只读排查命令并注明引用依据编号。\n");
        if (analysisContext != null && !analysisContext.isBlank()) {
            sb.append("【关联研判上下文】").append(analysisContext).append("\n");
        }
        sb.append("【检索到的内部安全知识片段】\n");
        if (refs.isEmpty()) {
            sb.append("（暂无直接命中切片，请结合通用网络与信息安全最佳实践谨慎回答并提示用户补充知识库）\n");
        } else {
            for (int i = 0; i < refs.size(); i++) {
                sb.append("[").append(i + 1).append("] ").append(refs.get(i).getTitle())
                        .append("：").append(refs.get(i).getContent()).append("\n");
            }
        }
        return sb.toString();
    }

    /**
     * 精准提取风险等级：优先解析「## 一、风险等级判定：XXX」标题行，避免正文中出现“未造成严重后果”误判为 CRITICAL
     */
    public String extractRiskLevel(String text) {
        if (text == null || text.isBlank()) {
            return "MEDIUM";
        }
        Matcher headingMatcher = HEADING_RISK_PATTERN.matcher(text);
        if (headingMatcher.find()) {
            return normalizeRiskToken(headingMatcher.group(1));
        }
        String head = text.length() > 160 ? text.substring(0, 160) : text;
        String upperHead = head.toUpperCase(Locale.ROOT);
        if (upperHead.contains("CRITICAL")) return "CRITICAL";
        if (upperHead.contains("HIGH")) return "HIGH";
        if (upperHead.contains("MEDIUM")) return "MEDIUM";
        if (upperHead.contains("LOW")) return "LOW";
        if (head.contains("严重")) return "CRITICAL";
        if (head.contains("高危")) return "HIGH";
        if (head.contains("低危")) return "LOW";
        return "MEDIUM";
    }

    /** 剔除顶部模式横幅与 Markdown 符号，优先提取「综合研判依据」作为简洁风险摘要 */
    public String extractRiskSummary(String text) {
        if (text == null || text.isBlank()) {
            return "智能体已完成风险研判，请查看详细处置建议。";
        }
        String body = text;
        Matcher sectionTwo = SECTION_TWO_PATTERN.matcher(text);
        if (sectionTwo.find() && !sectionTwo.group(1).isBlank()) {
            body = sectionTwo.group(1);
        } else {
            // 剔除首行引用提示横幅（> **[...]** ...）
            body = text.replaceFirst("(?m)^>\\s*.*\\R+", "");
        }
        String cleaned = body
                .replaceAll("[#*`>\\-]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        return truncate(cleaned, 180);
    }

    private String normalizeRiskToken(String token) {
        String upper = token.toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "CRITICAL", "严重" -> "CRITICAL";
            case "HIGH", "高危" -> "HIGH";
            case "LOW", "低危" -> "LOW";
            default -> "MEDIUM";
        };
    }

    private boolean isManager(LoginUser user) {
        return user != null && (user.hasRole("ADMIN") || user.hasRole("OPS_LEAD"));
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

    private List<Map<String, Object>> parseJsonListQuietly(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }
}
