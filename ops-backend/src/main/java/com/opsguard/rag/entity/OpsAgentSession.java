package com.opsguard.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ops_agent_session")
public class OpsAgentSession {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String sessionType;
    private Long taskId;
    private Long userId;
    private String sessionTitle;
    private String riskLevel;
    private String riskSummary;
    private String disposalPlan;
    private String citedChunksJson;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
