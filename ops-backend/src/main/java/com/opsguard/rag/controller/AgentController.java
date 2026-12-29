package com.opsguard.rag.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.common.api.Result;
import com.opsguard.common.security.UserContext;
import com.opsguard.rag.entity.OpsAgentMessage;
import com.opsguard.rag.entity.OpsAgentSession;
import com.opsguard.rag.mapper.OpsAgentMessageMapper;
import com.opsguard.rag.mapper.OpsAgentSessionMapper;
import com.opsguard.rag.service.AnalysisOrchestratorService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * RAG 运维智能体流式研判、多轮追问与独立知识库问答控制器（同学 B 负责）
 */
@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AnalysisOrchestratorService orchestratorService;
    private final OpsAgentSessionMapper sessionMapper;
    private final OpsAgentMessageMapper messageMapper;

    public AgentController(
            AnalysisOrchestratorService orchestratorService,
            OpsAgentSessionMapper sessionMapper,
            OpsAgentMessageMapper messageMapper
    ) {
        this.orchestratorService = orchestratorService;
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
    }

    /** 阶段二：基于阶段一确认后的查重与设备识别结果，开启 SSE 流式风险研判 */
    @GetMapping(value = "/analyze/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter analyzeStream(@RequestParam("taskId") Long taskId) {
        return orchestratorService.streamStageTwoAnalysis(taskId, UserContext.getUserId());
    }

    /** 结果页多轮追问（传 sessionId）或独立安全知识库问答（不传 sessionId） */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chatStream(@Valid @RequestBody ChatRequest req) {
        return orchestratorService.streamChat(req.getSessionId(), req.getQuestion(), UserContext.getUserId());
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
        return Result.ok(messageMapper.selectList(
                new LambdaQueryWrapper<OpsAgentMessage>()
                        .eq(OpsAgentMessage::getSessionId, id)
                        .orderByAsc(OpsAgentMessage::getId)
        ));
    }

    @Data
    public static class ChatRequest {
        private Long sessionId;
        @NotBlank(message = "请输入提问内容")
        private String question;
    }
}
