package com.opsguard.doc.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 运维文档与巡检记录实体（同学 C 负责）
 */
@Data
@TableName("ops_document")
public class OpsDocument {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    private Long categoryId;
    private String sourceType;
    private String fileName;
    private String fileType;
    private String filePath;
    private String plainContent;
    private Integer wordCount;
    private Integer auditStatus;
    private Long auditorId;
    private String auditRemark;
    private LocalDateTime auditedAt;
    private Integer syncedToKb;
    private Long creatorId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
