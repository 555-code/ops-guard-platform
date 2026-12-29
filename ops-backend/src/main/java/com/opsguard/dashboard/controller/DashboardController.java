package com.opsguard.dashboard.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.opsguard.asset.entity.OpsAsset;
import com.opsguard.asset.mapper.OpsAssetMapper;
import com.opsguard.common.api.Result;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.plagiarism.entity.OpsPlagiarismRecord;
import com.opsguard.plagiarism.mapper.OpsPlagiarismRecordMapper;
import com.opsguard.rag.entity.OpsAnalysisTask;
import com.opsguard.rag.mapper.OpsAnalysisTaskMapper;
import com.opsguard.ticket.entity.OpsRiskTicket;
import com.opsguard.ticket.mapper.OpsRiskTicketMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/**
 * ECharts 运维态势大屏统计接口（同学 A 负责扩展）
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final OpsDocumentMapper documentMapper;
    private final OpsPlagiarismRecordMapper plagiarismMapper;
    private final OpsAssetMapper assetMapper;
    private final OpsAnalysisTaskMapper taskMapper;
    private final OpsRiskTicketMapper ticketMapper;

    public DashboardController(
            OpsDocumentMapper documentMapper,
            OpsPlagiarismRecordMapper plagiarismMapper,
            OpsAssetMapper assetMapper,
            OpsAnalysisTaskMapper taskMapper,
            OpsRiskTicketMapper ticketMapper
    ) {
        this.documentMapper = documentMapper;
        this.plagiarismMapper = plagiarismMapper;
        this.assetMapper = assetMapper;
        this.taskMapper = taskMapper;
        this.ticketMapper = ticketMapper;
    }

    @GetMapping("/overview")
    public Result<Map<String, Object>> overview() {
        long docTotal = documentMapper.selectCount(null);
        long assetTotal = assetMapper.selectCount(null);
        long plagTotal = plagiarismMapper.selectCount(null);
        long plagAlerts = plagiarismMapper.selectCount(
                new LambdaQueryWrapper<OpsPlagiarismRecord>().eq(OpsPlagiarismRecord::getIsDuplicateAlert, 1)
        );
        long ticketTotal = ticketMapper.selectCount(null);
        long ticketClosed = ticketMapper.selectCount(
                new LambdaQueryWrapper<OpsRiskTicket>().eq(OpsRiskTicket::getTicketStatus, 3)
        );

        // 按风险等级聚合
        List<Map<String, Object>> riskDistribution = List.of(
                Map.of("name", "低危", "value", countTaskRisk("LOW")),
                Map.of("name", "中危", "value", countTaskRisk("MEDIUM")),
                Map.of("name", "高危", "value", countTaskRisk("HIGH")),
                Map.of("name", "严重", "value", countTaskRisk("CRITICAL"))
        );

        // 按设备类型聚合台账分布
        List<Map<String, Object>> assetDistribution = List.of(
                Map.of("name", "交换机", "value", countAssetType("SWITCH")),
                Map.of("name", "路由器", "value", countAssetType("ROUTER")),
                Map.of("name", "防火墙", "value", countAssetType("FIREWALL")),
                Map.of("name", "服务器", "value", countAssetType("SERVER"))
        );

        // 按工单状态聚合
        List<Map<String, Object>> ticketDistribution = List.of(
                Map.of("name", "待分派", "value", countTicketStatus(0)),
                Map.of("name", "处理中", "value", countTicketStatus(1)),
                Map.of("name", "待验收", "value", countTicketStatus(2)),
                Map.of("name", "已关闭", "value", countTicketStatus(3))
        );

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("summary", Map.of(
                "docTotal", docTotal,
                "assetTotal", assetTotal,
                "plagTotal", plagTotal,
                "plagAlertRate", plagTotal == 0 ? 0.0 : Math.round(plagAlerts * 1000.0 / plagTotal) / 10.0,
                "ticketTotal", ticketTotal,
                "ticketCloseRate", ticketTotal == 0 ? 0.0 : Math.round(ticketClosed * 1000.0 / ticketTotal) / 10.0
        ));
        data.put("riskDistribution", riskDistribution);
        data.put("assetDistribution", assetDistribution);
        data.put("ticketDistribution", ticketDistribution);
        return Result.ok(data);
    }

    private long countTaskRisk(String level) {
        return taskMapper.selectCount(new LambdaQueryWrapper<OpsAnalysisTask>().eq(OpsAnalysisTask::getOverallRisk, level));
    }

    private long countAssetType(String type) {
        return assetMapper.selectCount(new LambdaQueryWrapper<OpsAsset>().eq(OpsAsset::getDeviceType, type));
    }

    private long countTicketStatus(int status) {
        return ticketMapper.selectCount(new LambdaQueryWrapper<OpsRiskTicket>().eq(OpsRiskTicket::getTicketStatus, status));
    }
}
