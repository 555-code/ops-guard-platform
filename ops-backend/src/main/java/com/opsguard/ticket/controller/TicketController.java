package com.opsguard.ticket.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.asset.entity.OpsAsset;
import com.opsguard.asset.mapper.OpsAssetMapper;
import com.opsguard.common.api.Result;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.LoginUser;
import com.opsguard.common.security.RequireRole;
import com.opsguard.common.security.UserContext;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.system.entity.SysUser;
import com.opsguard.system.mapper.SysUserMapper;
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
import java.util.*;
import java.util.stream.Collectors;

/**
 * 运维风险处置工单闭环控制器（提单 -> 主管分派 -> 工程师处置 -> 主管验收关闭，含状态机与角色校验）
 */
@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final Set<String> VALID_RISK_LEVELS = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private final OpsRiskTicketMapper ticketMapper;
    private final SysUserMapper userMapper;
    private final OpsAssetMapper assetMapper;
    private final OpsDocumentMapper documentMapper;

    public TicketController(
            OpsRiskTicketMapper ticketMapper,
            SysUserMapper userMapper,
            OpsAssetMapper assetMapper,
            OpsDocumentMapper documentMapper
    ) {
        this.ticketMapper = ticketMapper;
        this.userMapper = userMapper;
        this.assetMapper = assetMapper;
        this.documentMapper = documentMapper;
    }

    /** 工单状态与高危汇总统计 */
    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        List<OpsRiskTicket> all = ticketMapper.selectList(
                new LambdaQueryWrapper<OpsRiskTicket>()
                        .select(OpsRiskTicket::getId, OpsRiskTicket::getTicketStatus, OpsRiskTicket::getRiskLevel)
        );
        long pendingAssign = 0, processing = 0, pendingVerify = 0, closed = 0, highOrCritical = 0;
        for (OpsRiskTicket t : all) {
            int s = t.getTicketStatus() == null ? 0 : t.getTicketStatus();
            switch (s) {
                case 0 -> pendingAssign++;
                case 1 -> processing++;
                case 2 -> pendingVerify++;
                case 3 -> closed++;
                default -> { }
            }
            if ("HIGH".equalsIgnoreCase(t.getRiskLevel()) || "CRITICAL".equalsIgnoreCase(t.getRiskLevel())) {
                highOrCritical++;
            }
        }
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("total", all.size());
        resp.put("pendingAssign", pendingAssign);
        resp.put("processing", processing);
        resp.put("pendingVerify", pendingVerify);
        resp.put("closed", closed);
        resp.put("highOrCritical", highOrCritical);
        return Result.ok(resp);
    }

    /** 分页条件查询风险处置单（附带创建人/处理人姓名，避免 N+1） */
    @GetMapping
    public Result<Map<String, Object>> pageTickets(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Integer ticketStatus,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String keyword
    ) {
        LambdaQueryWrapper<OpsRiskTicket> wrapper = new LambdaQueryWrapper<OpsRiskTicket>()
                .eq(ticketStatus != null, OpsRiskTicket::getTicketStatus, ticketStatus)
                .eq(riskLevel != null && !riskLevel.isBlank(), OpsRiskTicket::getRiskLevel, riskLevel)
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(OpsRiskTicket::getTicketNo, keyword.trim())
                        .or().like(OpsRiskTicket::getTitle, keyword.trim())
                        .or().like(OpsRiskTicket::getRiskDescription, keyword.trim())
                )
                .orderByDesc(OpsRiskTicket::getId);

        Page<OpsRiskTicket> page = ticketMapper.selectPage(new Page<>(current, size), wrapper);
        List<OpsRiskTicket> records = page.getRecords();
        Map<Long, String> userNameMap = loadUserNames(records);

        List<Map<String, Object>> enriched = records.stream()
                .map(t -> toTicketView(t, userNameMap, null, null))
                .toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("records", enriched);
        result.put("total", page.getTotal());
        result.put("current", page.getCurrent());
        result.put("size", page.getSize());
        return Result.ok(result);
    }

    /** 查看工单完整详情（含关联设备台账、来源文档、AI 处置建议与全流程记录） */
    @GetMapping("/{id}")
    public Result<Map<String, Object>> ticketDetail(@PathVariable Long id) {
        OpsRiskTicket ticket = requireTicket(id);
        Map<Long, String> userNameMap = loadUserNames(List.of(ticket));
        OpsAsset asset = ticket.getAssetId() != null ? assetMapper.selectById(ticket.getAssetId()) : null;
        OpsDocument doc = ticket.getDocId() != null ? documentMapper.selectById(ticket.getDocId()) : null;
        return Result.ok(toTicketView(ticket, userNameMap, asset, doc));
    }

    /** 工程师由智能体研判一键生成（或手动创建）风险处置单 */
    @PostMapping
    @OperLog(module = "风险工单", action = "创建风险处置单")
    public Result<OpsRiskTicket> createTicket(@Valid @RequestBody CreateTicketRequest req) {
        String level = (req.getRiskLevel() == null || req.getRiskLevel().isBlank())
                ? "MEDIUM"
                : req.getRiskLevel().trim().toUpperCase(Locale.ROOT);
        if (!VALID_RISK_LEVELS.contains(level)) {
            throw new BizException(400, "非法风险等级，仅允许 LOW/MEDIUM/HIGH/CRITICAL");
        }
        OpsRiskTicket ticket = new OpsRiskTicket();
        ticket.setTicketNo("TK-" + LocalDate.now().format(DATE_FMT) + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        ticket.setTitle(req.getTitle().trim());
        ticket.setSessionId(req.getSessionId());
        ticket.setDocId(req.getDocId());
        ticket.setAssetId(req.getAssetId());
        ticket.setRiskLevel(level);
        ticket.setRiskDescription(req.getRiskDescription().trim());
        ticket.setAiSuggestion(req.getAiSuggestion());
        ticket.setTicketStatus(0);
        ticket.setCreatorId(UserContext.getUserId());
        ticketMapper.insert(ticket);
        return Result.ok(ticket);
    }

    /** 运维主管分派处理人（允许待分派 0 -> 处理中 1，或处理中 1 改派） */
    @PutMapping("/{id}/assign")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "风险工单", action = "分派风险处置单")
    public Result<OpsRiskTicket> assignTicket(@PathVariable Long id, @Valid @RequestBody AssignRequest req) {
        OpsRiskTicket ticket = requireTicket(id);
        validateTransitionForAssign(ticket.getTicketStatus());
        SysUser assignee = userMapper.selectById(req.getAssigneeId());
        if (assignee == null || !Integer.valueOf(1).equals(assignee.getStatus())) {
            throw new BizException(400, "被指派的处理人不存在或已被停用");
        }
        ticket.setAssigneeId(req.getAssigneeId());
        ticket.setTicketStatus(1);
        ticketMapper.updateById(ticket);
        return Result.ok(ticket);
    }

    /** 运维工程师提交处置反馈（仅允许处理中 1 -> 待验收 2，且校验为被指派人或主管/管理员） */
    @PutMapping("/{id}/handle")
    @OperLog(module = "风险工单", action = "提交处置反馈")
    public Result<OpsRiskTicket> handleTicket(@PathVariable Long id, @Valid @RequestBody HandleRequest req) {
        OpsRiskTicket ticket = requireTicket(id);
        validateTransitionForHandle(ticket.getTicketStatus());
        LoginUser current = UserContext.get();
        boolean isManager = current.hasRole("ADMIN") || current.hasRole("OPS_LEAD");
        if (!isManager && ticket.getAssigneeId() != null && !Objects.equals(ticket.getAssigneeId(), current.getUserId())) {
            throw new BizException(403, "仅被指派的责任工程师或运维主管可提交该工单处置反馈");
        }
        ticket.setHandleResult(req.getHandleResult().trim());
        ticket.setTicketStatus(2);
        ticketMapper.updateById(ticket);
        return Result.ok(ticket);
    }

    /** 运维主管验收关闭（仅允许待验收 2 -> 已关闭 3，或驳回退回处理中 1） */
    @PutMapping("/{id}/verify")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "风险工单", action = "验收风险处置单")
    public Result<OpsRiskTicket> verifyTicket(@PathVariable Long id, @Valid @RequestBody VerifyRequest req) {
        OpsRiskTicket ticket = requireTicket(id);
        validateTransitionForVerify(ticket.getTicketStatus());
        ticket.setVerifierId(UserContext.getUserId());
        ticket.setVerifyRemark(req.getVerifyRemark() != null ? req.getVerifyRemark().trim() : null);
        if (Boolean.TRUE.equals(req.getApproved())) {
            ticket.setTicketStatus(3);
            ticket.setClosedAt(LocalDateTime.now());
        } else {
            ticket.setTicketStatus(1);
        }
        ticketMapper.updateById(ticket);
        return Result.ok(ticket);
    }

    public static void validateTransitionForAssign(Integer currentStatus) {
        if (currentStatus == null || (currentStatus != 0 && currentStatus != 1)) {
            throw new BizException(400, "当前工单状态不允许分派（仅待分派或处理中工单可分派）");
        }
    }

    public static void validateTransitionForHandle(Integer currentStatus) {
        if (!Integer.valueOf(1).equals(currentStatus)) {
            throw new BizException(400, "仅「处理中」状态的工单允许提交处置反馈");
        }
    }

    public static void validateTransitionForVerify(Integer currentStatus) {
        if (!Integer.valueOf(2).equals(currentStatus)) {
            throw new BizException(400, "仅「待验收」状态的工单允许执行主管验收");
        }
    }

    private Map<Long, String> loadUserNames(List<OpsRiskTicket> tickets) {
        Set<Long> ids = new HashSet<>();
        for (OpsRiskTicket t : tickets) {
            if (t.getCreatorId() != null) ids.add(t.getCreatorId());
            if (t.getAssigneeId() != null) ids.add(t.getAssigneeId());
            if (t.getVerifierId() != null) ids.add(t.getVerifierId());
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(SysUser::getId, u -> u.getRealName() + " (" + u.getUsername() + ")", (a, b) -> a));
    }

    private Map<String, Object> toTicketView(
            OpsRiskTicket t,
            Map<Long, String> userNameMap,
            OpsAsset asset,
            OpsDocument doc
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("ticketNo", t.getTicketNo());
        m.put("title", t.getTitle());
        m.put("sessionId", t.getSessionId());
        m.put("docId", t.getDocId());
        m.put("assetId", t.getAssetId());
        m.put("riskLevel", t.getRiskLevel());
        m.put("riskDescription", t.getRiskDescription());
        m.put("aiSuggestion", t.getAiSuggestion());
        m.put("ticketStatus", t.getTicketStatus());
        m.put("creatorId", t.getCreatorId());
        m.put("creatorName", t.getCreatorId() != null ? userNameMap.getOrDefault(t.getCreatorId(), "用户#" + t.getCreatorId()) : "-");
        m.put("assigneeId", t.getAssigneeId());
        m.put("assigneeName", t.getAssigneeId() != null ? userNameMap.getOrDefault(t.getAssigneeId(), "用户#" + t.getAssigneeId()) : "未分派");
        m.put("handleResult", t.getHandleResult());
        m.put("verifierId", t.getVerifierId());
        m.put("verifierName", t.getVerifierId() != null ? userNameMap.getOrDefault(t.getVerifierId(), "用户#" + t.getVerifierId()) : "-");
        m.put("verifyRemark", t.getVerifyRemark());
        m.put("closedAt", t.getClosedAt());
        m.put("createdAt", t.getCreatedAt());
        m.put("updatedAt", t.getUpdatedAt());
        if (asset != null) {
            m.put("assetName", asset.getAssetName());
            m.put("assetModelCode", asset.getModelCode());
            m.put("assetLocation", asset.getLocation());
        }
        if (doc != null) {
            m.put("docTitle", doc.getTitle());
        }
        return m;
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
