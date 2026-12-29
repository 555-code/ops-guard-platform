package com.opsguard.plagiarism.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigInteger;
import java.time.LocalDateTime;

/**
 * 64位 SimHash 指纹与 4段×16bit LSH 分桶索引实体（同学 C 负责）
 */
@Data
@TableName("ops_simhash_index")
public class OpsSimhashIndex {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long docId;
    /** 使用 BigInteger 映射 MySQL BIGINT UNSIGNED，避免最高位为 1 时溢出 */
    private BigInteger simhashVal;
    private String simhashHex;
    @TableField("bucket_1")
    private Integer bucket1;
    @TableField("bucket_2")
    private Integer bucket2;
    @TableField("bucket_3")
    private Integer bucket3;
    @TableField("bucket_4")
    private Integer bucket4;
    private Integer tokenCount;
    private LocalDateTime createdAt;
}
