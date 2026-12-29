package com.opsguard.rag.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.opsguard.rag.entity.KbKnowledgeChunk;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

public interface KbKnowledgeChunkMapper extends BaseMapper<KbKnowledgeChunk> {

    /** 利用 MySQL 8 ngram 全文索引进行中文/型号关键词召回（BM25 相关性排序） */
    @Select("""
            SELECT id, source_doc_id, source_title, knowledge_type, device_model_tag,
                   chunk_index, chunk_title, chunk_content, embedding_model, enabled, creator_id, created_at
            FROM kb_knowledge_chunk
            WHERE enabled = 1
              AND MATCH(chunk_title, chunk_content) AGAINST(#{query} IN NATURAL LANGUAGE MODE)
            ORDER BY MATCH(chunk_title, chunk_content) AGAINST(#{query} IN NATURAL LANGUAGE MODE) DESC
            LIMIT #{limit}
            """)
    List<KbKnowledgeChunk> searchByFullText(@Param("query") String query, @Param("limit") int limit);
}
