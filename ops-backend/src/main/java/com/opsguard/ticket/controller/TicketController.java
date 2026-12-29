package com.opsguard.ticket.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.api.Result;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.RequireRole;
import com.opsguard.common.security.UserContext;
import com.opsguard.ticket.entity.OpsRiskTicket;
import com.opsguard.ticket.mapper.OpsRiskTicketMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 运维风险处置工单闭环控制器（提单 -> 主管分派 -> 工程师处置 -> 主管验收关闭）
 */
@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private final OpsRiskTicketMapper ticketMapper;

    public TicketController(OpsRiskTicketMapper ticketMapper) {
        this.ticketMapper = ticketMapper;
    }

    @GetMapping
    public Result<Page<OpsRiskTicket>> pageTickets(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Integer ticketStatus,
            @RequestParam(required = false) String riskLevel
    ) {
        LambdaQueryWrapper<OpsRiskTicket> wrapper = new LambdaQueryWrapper<OpsRiskTicket>()
                .eq(ticketStatus != null, OpsRiskTicket::getTicketStatus, ticketStatus)
                .eq(riskLevel != null && !riskLevel.isBlank(), OpsRiskTicket::getRiskLevel, riskLevel)
                .orderByDesc(OpsRiskTicket::getId);
        return Result.ok(ticketMapper.selectPage(new Page<>(current, size), wrapper));
    }

    /** 工程师由智能体研判一键生成风险处置单 */
    @PostMapping
    @OperLog(module = "风险工单", action = "创建风险处置单")
    public Result<OpsRiskTicket> createTicket(@Valid @RequestBody CreateTicketRequest req) {
        OpsRiskTicket ticket = new OpsRiskTicket();
        ticket.setTicketNo("TK-" + LocalDate.now().format(DATE_FMT) + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        ticket.setTitle(req.getTitle());
        ticket.setSessionId(req.getSessionId());
        ticket.setDocId(req.getDocId());
        ticket.setAssetId(req.getAssetId());
        ticket.setRiskLevel(req.getRiskLevel() == null || req.getRiskLevel().isBlank() ? "MEDIUM" : req.getRiskLevel());
        ticket.setRiskDescription(req.getRiskDescription());
        ticket.setAiSuggestion(req.getAiSuggestion());
        ticket.setTicketStatus(0);
        ticket.setCreatorId(UserContext.getUserId());
        ticketMapper.insert(ticket);
        return Result.ok(ticket);
    }

    /** 运维主管分派处理人 */
    @PutMapping("/{id}/assign")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "风险工单", action = "分派风险处置单")
    public Result<OpsRiskTicket> assignTicket(@PathVariable Long id, @Valid @RequestBody AssignRequest req) {
        OpsRiskTicket ticket = requireTicket(id);
        ticket.setAssigneeId(req.getAssigneeId());
        ticket.setTicketStatus(1);
        ticketMapper.updateById(ticket);
        return Result.ok(ticket);
    }

    /** 运维工程师提交处置反馈 */
    @PutMapping("/{id}/handle")
    @OperLog(module = "风险工单", action = "提交处置反馈")
    public Result<OpsRiskTicket> handleTicket(@PathVariable Long id, @Valid @RequestBody HandleRequest req) {
        OpsRiskTicket ticket = requireTicket(id);
        ticket.setHandleResult(req.getHandleResult());
        ticket.setTicketStatus(2);
        ticketMapper.updateById(ticket);
        return Result.ok(ticket);
    }

    /** 运维主管验收关闭（approved=true 关闭，false 退回处理中） */
    @PutMapping("/{id}/verify")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "风险工单", action = "验收风险处置单")
    public Result<OpsRiskTicket> verifyTicket(@PathVariable Long id, @Valid @RequestBody VerifyRequest req) {
        OpsRiskTicket ticket = requireTicket(id);
        ticket.setVerifierId(UserContext.getUserId());
        ticket.setVerifyRemark(req.getVerifyRemark());
        if (Boolean.TRUE.equals(req.getApproved())) {
            ticket.setTicketStatus(3);
            ticket.setClosedAt(LocalDateTime.now());
        } else {
            ticket.setTicketStatus(1);
        }
        ticketMapper.updateById(ticket);
        return Result.ok(ticket);
    }

    private OpsRiskTicket requireTicket(Long id) {
        OpsRiskTicket ticket = ticketMapper.selectById(id);
        if (ticket == null) {
            throw new BizException(404, "风险处置单不存在");
        }
        return ticket;
    }

    @Data
    public static class CreateTicketRequest {
        @NotBlank(message = "工单标题不能为空")
        private String title;
        private Long sessionId;
        private Long docId;
        private Long assetId;
        private String riskLevel;
        @NotBlank(message = "风险描述不能为空")
        private String riskDescription;
        private String aiSuggestion;
    }

    @Data
    public static class AssignRequest {
        @NotNull(message = "请选择指派的运维工程师")
        private Long assigneeId;
    }

    @Data
    public static class HandleRequest {
        @NotBlank(message = "请填写处置过程与结果")
        private String handleResult;
    }

    @Data
    public static class VerifyRequest {
        @NotNull(message = "请选择是否验收通过")
        private Boolean approved;
        private String verifyRemark;
    }
}
