package com.opsguard.rag.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.common.api.Result;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.UserContext;
import com.opsguard.rag.entity.OpsAgentMessage;
import com.opsguard.rag.entity.OpsAgentSession;
import com.opsguard.rag.mapper.OpsAgentSessionMapper;
import com.opsguard.rag.service.AnalysisOrchestratorService;
import com.opsguard.rag.service.LlmStreamClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * RAG 运维智能体流式研判、多轮追问与独立知识库问答控制器（同学 B 负责）
 */
@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AnalysisOrchestratorService orchestratorService;
    private final OpsAgentSessionMapper sessionMapper;
    private final LlmStreamClient llmStreamClient;

    public AgentController(
            AnalysisOrchestratorService orchestratorService,
            OpsAgentSessionMapper sessionMapper,
            LlmStreamClient llmStreamClient
    ) {
        this.orchestratorService = orchestratorService;
        this.sessionMapper = sessionMapper;
        this.llmStreamClient = llmStreamClient;
    }

    /** 查询智能体引擎运行模式（是否接入外部 LLM / Embedding，不暴露密钥） */
    @GetMapping("/status")
    public Result<Map<String, Object>> engineStatus() {
        return Result.ok(llmStreamClient.getEngineStatus());
    }

    /** 阶段二：基于阶段一确认后的查重与设备识别结果，开启 SSE 流式风险研判 */
    @GetMapping(value = "/analyze/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter analyzeStream(@RequestParam("taskId") Long taskId) {
        return orchestratorService.streamStageTwoAnalysis(taskId, UserContext.get());
    }

    /** 结果页多轮追问（传 sessionId）或独立安全知识库问答（不传 sessionId，可选传 deviceModelTag 定向检索） */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@Valid @RequestBody ChatRequest req) {
        return orchestratorService.streamChat(req.getSessionId(), req.getQuestion(), req.getDeviceModelTag(), UserContext.get());
    }

    @GetMapping("/sessions")
    public Result<List<OpsAgentSession>> listMySessions(@RequestParam(required = false) String sessionType) {
        LambdaQueryWrapper<OpsAgentSession> wrapper = new LambdaQueryWrapper<OpsAgentSession>()
                .eq(OpsAgentSession::getUserId, UserContext.getUserId())
                .eq(sessionType != null && !sessionType.isBlank(), OpsAgentSession::getSessionType, sessionType)
                .orderByDesc(OpsAgentSession::getId)
                .last("LIMIT 30");
        return Result.ok(sessionMapper.selectList(wrapper));
    }

    @GetMapping("/sessions/{id}/messages")
    public Result<List<OpsAgentMessage>> sessionMessages(@PathVariable Long id) {
        return Result.ok(orchestratorService.getSessionMessages(id, UserContext.get()));
    }

    @DeleteMapping("/sessions/{id}")
    @OperLog(module = "智能体问答", action = "删除历史会话")
    public Result<Void> deleteSession(@PathVariable Long id) {
        orchestratorService.deleteSession(id, UserContext.get());
        return Result.ok();
    }

    @Data
    public static class ChatRequest {
        private Long sessionId;
        private String deviceModelTag;
        @NotBlank(message = "请输入提问内容")
        private String question;
    }
}
