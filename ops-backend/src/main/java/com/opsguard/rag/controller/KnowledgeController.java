package com.opsguard.rag.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.api.Result;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.RequireRole;
import com.opsguard.common.security.UserContext;
import com.opsguard.doc.service.DocumentParserService;
import com.opsguard.rag.entity.KbKnowledgeChunk;
import com.opsguard.rag.mapper.KbKnowledgeChunkMapper;
import com.opsguard.rag.service.HybridRagService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 运维安全知识库切片管理控制器（同学 B 负责）
 */
@RestController
@RequestMapping("/api/kb")
public class KnowledgeController {

    private final KbKnowledgeChunkMapper chunkMapper;
    private final HybridRagService hybridRagService;
    private final DocumentParserService parserService;

    public KnowledgeController(
            KbKnowledgeChunkMapper chunkMapper,
            HybridRagService hybridRagService,
            DocumentParserService parserService
    ) {
        this.chunkMapper = chunkMapper;
        this.hybridRagService = hybridRagService;
        this.parserService = parserService;
    }

    @GetMapping("/chunks")
    public Result<Page<KbKnowledgeChunk>> pageChunks(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String knowledgeType,
            @RequestParam(required = false) String deviceModelTag,
            @RequestParam(required = false) Integer enabled
    ) {
        LambdaQueryWrapper<KbKnowledgeChunk> wrapper = new LambdaQueryWrapper<KbKnowledgeChunk>()
                .select(KbKnowledgeChunk.class, info -> !"embedding_json".equals(info.getColumn()))
                .eq(knowledgeType != null && !knowledgeType.isBlank(), KbKnowledgeChunk::getKnowledgeType, knowledgeType)
                .eq(deviceModelTag != null && !deviceModelTag.isBlank(), KbKnowledgeChunk::getDeviceModelTag, deviceModelTag)
                .eq(enabled != null, KbKnowledgeChunk::getEnabled, enabled)
                .and(keyword != null && !keyword.isBlank(), w -> w
                        .like(KbKnowledgeChunk::getSourceTitle, keyword.trim())
                        .or().like(KbKnowledgeChunk::getChunkTitle, keyword.trim())
                        .or().like(KbKnowledgeChunk::getChunkContent, keyword.trim())
                )
                .orderByDesc(KbKnowledgeChunk::getId);
        return Result.ok(chunkMapper.selectPage(new Page<>(current, size), wrapper));
    }

    /** 知识库概览统计（总数、向量化覆盖数、内存缓存数、按分类分布） */
    @GetMapping("/stats")
    public Result<Map<String, Object>> stats() {
        return Result.ok(hybridRagService.getKbStats());
    }

    /** 混合检索实时测试接口（便于答辩展示 BM25 + 向量 RRF 召回打分细节） */
    @GetMapping("/search-test")
    public Result<List<HybridRagService.RetrievedChunk>> searchTest(
            @RequestParam("query") String query,
            @RequestParam(required = false) String deviceModelTag,
            @RequestParam(defaultValue = "5") int topK
    ) {
        return Result.ok(hybridRagService.hybridSearch(query, deviceModelTag, topK));
    }

    /** 导入文本并自动段落/句子感知滑动窗口切片 + 生成语义向量 */
    @PostMapping("/import")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "安全知识库", action = "导入运维知识文本切片")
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

    /** 上传 .md / .txt / .docx / .pdf 安全规范文件并自动切片入库 */
    @PostMapping(value = "/import-file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "安全知识库", action = "上传知识文件切片入库")
    public Result<Map<String, Object>> importKnowledgeFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "knowledgeType", defaultValue = "SOP") String knowledgeType,
            @RequestParam(value = "deviceModelTag", required = false) String deviceModelTag
    ) {
        String plainText = parserService.extractPlainText(file);
        String resolvedTitle = (title != null && !title.isBlank())
                ? title.trim()
                : (file.getOriginalFilename() != null ? file.getOriginalFilename().replaceFirst("\\.[^.]+$", "") : "上传知识文档");
        int count = hybridRagService.ingestRawText(
                null,
                resolvedTitle,
                knowledgeType,
                deviceModelTag,
                plainText,
                UserContext.getUserId()
        );
        return Result.ok(Map.of("chunksCreated", count, "title", resolvedTitle, "wordCount", plainText.length()));
    }

    /** 编辑知识切片内容、分类、关联设备型号或启停状态 */
    @PutMapping("/chunks/{id}")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "安全知识库", action = "更新知识切片")
    public Result<KbKnowledgeChunk> updateChunk(@PathVariable Long id, @RequestBody UpdateChunkRequest req) {
        KbKnowledgeChunk updated = hybridRagService.updateChunk(
                id,
                req.getChunkTitle(),
                req.getKnowledgeType(),
                req.getDeviceModelTag(),
                req.getChunkContent(),
                req.getEnabled()
        );
        updated.setEmbeddingJson(null);
        return Result.ok(updated);
    }

    /** 批量补全向量索引并刷新内存向量缓存 */
    @PostMapping("/reindex")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "安全知识库", action = "重建知识库语义向量索引")
    public Result<Map<String, Object>> reindex(@RequestParam(defaultValue = "false") boolean forceAll) {
        return Result.ok(hybridRagService.reindexEmbeddings(forceAll));
    }

    @DeleteMapping("/chunks/{id}")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "安全知识库", action = "删除知识切片")
    public Result<Void> deleteChunk(@PathVariable Long id) {
        hybridRagService.deleteChunk(id);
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

    @Data
    public static class UpdateChunkRequest {
        private String chunkTitle;
        private String knowledgeType;
        private String deviceModelTag;
        private String chunkContent;
        private Integer enabled;
    }
}
