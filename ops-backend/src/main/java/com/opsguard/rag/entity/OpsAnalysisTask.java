package com.opsguard.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ops_analysis_task")
public class OpsAnalysisTask {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long docId;
    private Long creatorId;
    private String plagiarismStatus;
    private String visionStatus;
    private String agentStatus;
    private String overallRisk;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
