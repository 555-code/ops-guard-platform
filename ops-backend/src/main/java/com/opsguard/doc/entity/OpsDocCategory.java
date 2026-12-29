package com.opsguard.doc.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 树形运维文档目录实体（同学 C 负责）
 */
@Data
@TableName("ops_doc_category")
public class OpsDocCategory {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long parentId;
    private String categoryName;
    private Integer sortOrder;
    private String description;
    private LocalDateTime createdAt;

    @TableField(exist = false)
    private List<OpsDocCategory> children = new ArrayList<>();
}
