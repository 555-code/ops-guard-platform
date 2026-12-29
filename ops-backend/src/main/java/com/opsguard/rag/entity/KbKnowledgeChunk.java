package com.opsguard.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("kb_knowledge_chunk")
public class KbKnowledgeChunk {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sourceDocId;
    private String sourceTitle;
    private String knowledgeType;
    private String deviceModelTag;
    private Integer chunkIndex;
    private String chunkTitle;
    private String chunkContent;
    private String embeddingModel;
    private String embeddingJson;
    private Integer enabled;
    private Long creatorId;
    private LocalDateTime createdAt;
}
