package com.opsguard.ticket.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 运维风险处置工单实体（同学 B 负责）
 */
@Data
@TableName("ops_risk_ticket")
public class OpsRiskTicket {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String ticketNo;
    private String title;
    private Long sessionId;
    private Long docId;
    private Long assetId;
    private String riskLevel;
    private String riskDescription;
    private String aiSuggestion;
    private Integer ticketStatus;
    private Long creatorId;
    private Long assigneeId;
    private String handleResult;
    private Long verifierId;
    private String verifyRemark;
    private LocalDateTime closedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
