package com.opsguard.doc.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.api.Result;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.RequireRole;
import com.opsguard.common.security.UserContext;
import com.opsguard.doc.entity.OpsDocCategory;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocCategoryMapper;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.doc.service.DocumentParserService;
import com.opsguard.rag.service.HybridRagService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 运维文档目录、文档解析、列表与审核发布流控制器（同学 C 负责）
 */
@RestController
@RequestMapping("/api")
public class DocController {

    private final OpsDocCategoryMapper categoryMapper;
    private final OpsDocumentMapper documentMapper;
    private final DocumentParserService parserService;
    private final HybridRagService hybridRagService;

    public DocController(
            OpsDocCategoryMapper categoryMapper,
            OpsDocumentMapper documentMapper,
            DocumentParserService parserService,
            HybridRagService hybridRagService
    ) {
        this.categoryMapper = categoryMapper;
        this.documentMapper = documentMapper;
        this.parserService = parserService;
        this.hybridRagService = hybridRagService;
    }

    @GetMapping("/doc/categories/tree")
    public Result<List<OpsDocCategory>> categoryTree() {
        List<OpsDocCategory> all = categoryMapper.selectList(
                new LambdaQueryWrapper<OpsDocCategory>().orderByAsc(OpsDocCategory::getParentId, OpsDocCategory::getSortOrder)
        );
        Map<Long, OpsDocCategory> map = new LinkedHashMap<>();
        all.forEach(c -> {
            c.setChildren(new ArrayList<>());
            map.put(c.getId(), c);
        });
        List<OpsDocCategory> roots = new ArrayList<>();
        for (OpsDocCategory c : all) {
            if (c.getParentId() == null || c.getParentId() == 0L) {
                roots.add(c);
            } else {
                OpsDocCategory p = map.get(c.getParentId());
                if (p != null) {
                    p.getChildren().add(c);
                } else {
                    roots.add(c);
                }
            }
        }
        return Result.ok(roots);
    }

    @PostMapping("/doc/categories")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "文档目录", action = "新增文档目录")
    public Result<OpsDocCategory> createCategory(@RequestBody OpsDocCategory category) {
        if (category.getParentId() == null) {
            category.setParentId(0L);
        }
        if (category.getSortOrder() == null) {
            category.setSortOrder(0);
        }
        categoryMapper.insert(category);
        return Result.ok(category);
    }

    @GetMapping("/docs")
    public Result<Page<OpsDocument>> pageDocs(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Integer auditStatus
    ) {
        LambdaQueryWrapper<OpsDocument> wrapper = new LambdaQueryWrapper<OpsDocument>()
                .eq(categoryId != null, OpsDocument::getCategoryId, categoryId)
                .eq(auditStatus != null, OpsDocument::getAuditStatus, auditStatus)
                .like(keyword != null && !keyword.isBlank(), OpsDocument::getTitle, keyword)
                .orderByDesc(OpsDocument::getId);
        return Result.ok(documentMapper.selectPage(new Page<>(current, size), wrapper));
    }

    @GetMapping("/docs/{id}")
    public Result<OpsDocument> getDoc(@PathVariable Long id) {
        OpsDocument doc = documentMapper.selectById(id);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        return Result.ok(doc);
    }

    /** 试解析上传的 .docx/.pdf/.md/.txt 返回纯文本，方便工作台前端回显编辑 */
    @PostMapping("/docs/parse")
    public Result<Map<String, Object>> previewParse(@RequestParam("file") MultipartFile file) {
        String plainText = parserService.extractPlainText(file);
        return Result.ok(Map.of(
                "fileName", file.getOriginalFilename() == null ? "" : file.getOriginalFilename(),
                "wordCount", plainText.length(),
                "plainContent", plainText
        ));
    }

    /** 工程师提交草稿进入待审核状态 */
    @PutMapping("/docs/{id}/submit-audit")
    @OperLog(module = "文档管理", action = "提交文档审核")
    public Result<OpsDocument> submitAudit(@PathVariable Long id) {
        OpsDocument doc = documentMapper.selectById(id);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        doc.setAuditStatus(1);
        documentMapper.updateById(doc);
        return Result.ok(doc);
    }

    /** 运维主管审核文档（2-通过发布 / 3-驳回），勾选 syncToKb=true 时同步切片入安全知识库 */
    @PutMapping("/docs/{id}/audit")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "文档审核", action = "审核运维文档")
    public Result<OpsDocument> auditDoc(@PathVariable Long id, @Valid @RequestBody AuditRequest req) {
        OpsDocument doc = documentMapper.selectById(id);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        if (req.getAuditStatus() != 2 && req.getAuditStatus() != 3) {
            throw new BizException("审核状态仅支持 2(发布) 或 3(驳回)");
        }
        doc.setAuditStatus(req.getAuditStatus());
        doc.setAuditorId(UserContext.getUserId());
        doc.setAuditRemark(req.getAuditRemark());
        doc.setAuditedAt(LocalDateTime.now());

        if (req.getAuditStatus() == 2 && Boolean.TRUE.equals(req.getSyncToKb())) {
            hybridRagService.ingestDocumentToKb(doc, null);
            doc.setSyncedToKb(1);
        }
        documentMapper.updateById(doc);
        return Result.ok(doc);
    }

    @Data
    public static class AuditRequest {
        @NotNull(message = "请选择审核结果")
        private Integer auditStatus;
        private String auditRemark;
        private Boolean syncToKb = true;
    }
}
