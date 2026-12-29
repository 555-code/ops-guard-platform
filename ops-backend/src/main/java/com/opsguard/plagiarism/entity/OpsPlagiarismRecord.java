package com.opsguard.plagiarism.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 文档查重报告记录实体（同学 C 负责）
 */
@Data
@TableName("ops_plagiarism_record")
public class OpsPlagiarismRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long taskId;
    private Long docId;
    private String simhashHex;
    private Integer candidateCount;
    private Integer minHammingDistance;
    private BigDecimal maxSimilarity;
    private Integer isDuplicateAlert;
    private String matchedDocsJson;
    private Integer costMs;
    private LocalDateTime createdAt;
}
