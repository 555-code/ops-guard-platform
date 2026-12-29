package com.opsguard.rag.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.api.Result;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.RequireRole;
import com.opsguard.common.security.UserContext;
import com.opsguard.rag.entity.KbKnowledgeChunk;
import com.opsguard.rag.mapper.KbKnowledgeChunkMapper;
import com.opsguard.rag.service.HybridRagService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 运维安全知识库切片管理控制器（同学 B 负责）
 */
@RestController
@RequestMapping("/api/kb")
public class KnowledgeController {

    private final KbKnowledgeChunkMapper chunkMapper;
    private final HybridRagService hybridRagService;

    public KnowledgeController(KbKnowledgeChunkMapper chunkMapper, HybridRagService hybridRagService) {
        this.chunkMapper = chunkMapper;
        this.hybridRagService = hybridRagService;
    }

    @GetMapping("/chunks")
    public Result<Page<KbKnowledgeChunk>> pageChunks(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String deviceModelTag
    ) {
        LambdaQueryWrapper<KbKnowledgeChunk> wrapper = new LambdaQueryWrapper<KbKnowledgeChunk>()
                .select(KbKnowledgeChunk.class, info -> !"embedding_json".equals(info.getColumn()))
                .eq(deviceModelTag != null && !deviceModelTag.isBlank(), KbKnowledgeChunk::getDeviceModelTag, deviceModelTag)
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(KbKnowledgeChunk::getSourceTitle, keyword)
                        .or().like(KbKnowledgeChunk::getChunkContent, keyword)
                )
                .orderByDesc(KbKnowledgeChunk::getId);
        return Result.ok(chunkMapper.selectPage(new Page<>(current, size), wrapper));
    }

    /** 导入文本并自动滑动窗口切片 + 生成语义向量 */
    @PostMapping("/import")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "安全知识库", action = "导入运维知识文档切片")
    public Result<Map<String, Object>> importKnowledge(@Valid @RequestBody ImportKnowledgeRequest req) {
        int count = hybridRagService.ingestRawText(
                null,
                req.getTitle(),
                req.getKnowledgeType(),
                req.getDeviceModelTag(),
                req.getContent(),
                UserContext.getUserId()
        );
        return Result.ok(Map.of("chunksCreated", count));
    }

    @DeleteMapping("/chunks/{id}")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "安全知识库", action = "删除知识切片")
    public Result<Void> deleteChunk(@PathVariable Long id) {
        chunkMapper.deleteById(id);
        return Result.ok();
    }

    @Data
    public static class ImportKnowledgeRequest {
        @NotBlank(message = "知识文档标题不能为空")
        private String title;
        private String knowledgeType = "SOP";
        private String deviceModelTag;
        @NotBlank(message = "知识正文不能为空")
        private String content;
    }
}
