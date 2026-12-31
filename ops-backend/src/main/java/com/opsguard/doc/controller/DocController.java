package com.opsguard.doc.controller;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.annotation.ExcelProperty;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.api.Result;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.RequireRole;
import com.opsguard.doc.entity.OpsDocCategory;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocCategoryMapper;
import com.opsguard.doc.service.DocCategoryService;
import com.opsguard.doc.service.DocumentManageService;
import com.opsguard.doc.service.DocumentParserService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 运维文档目录、文档上传/编辑/删除、解析预览、列表与审核发布流控制器（同学 C 负责）
 */
@RestController
@RequestMapping("/api")
public class DocController {

    private final DocCategoryService categoryService;
    private final DocumentManageService documentManageService;
    private final DocumentParserService parserService;
    private final OpsDocCategoryMapper categoryMapper;

    public DocController(
            DocCategoryService categoryService,
            DocumentManageService documentManageService,
            DocumentParserService parserService,
            OpsDocCategoryMapper categoryMapper
    ) {
        this.categoryService = categoryService;
        this.documentManageService = documentManageService;
        this.parserService = parserService;
        this.categoryMapper = categoryMapper;
    }

    // ==================== 树形文档目录 ====================

    @GetMapping("/doc/categories/tree")
    public Result<List<OpsDocCategory>> categoryTree() {
        return Result.ok(categoryService.tree());
    }

    @PostMapping("/doc/categories")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "文档目录", action = "新增文档目录")
    public Result<OpsDocCategory> createCategory(@RequestBody OpsDocCategory category) {
        return Result.ok(categoryService.create(category));
    }

    @PutMapping("/doc/categories/{id}")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "文档目录", action = "编辑文档目录")
    public Result<OpsDocCategory> updateCategory(@PathVariable("id") Long id, @RequestBody OpsDocCategory category) {
        return Result.ok(categoryService.update(id, category));
    }

    @DeleteMapping("/doc/categories/{id}")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "文档目录", action = "删除文档目录")
    public Result<Void> deleteCategory(@PathVariable("id") Long id) {
        categoryService.delete(id);
        return Result.ok();
    }

    // ==================== 运维文档管理 ====================

    @GetMapping("/docs")
    public Result<Page<OpsDocument>> pageDocs(
            @RequestParam(value = "current", defaultValue = "1") long current,
            @RequestParam(value = "size", defaultValue = "10") long size,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "auditStatus", required = false) Integer auditStatus,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime
    ) {
        return Result.ok(documentManageService.page(current, size, keyword, categoryId, auditStatus, null, startTime, endTime));
    }

    @GetMapping("/docs/{id}")
    public Result<OpsDocument> getDoc(@PathVariable("id") Long id) {
        return Result.ok(documentManageService.getVisible(id));
    }

    /** 新增文档草稿：支持文件上传（docx/pdf/md/txt）或在线录入正文二选一，并同步执行查重 */
    @PostMapping("/docs")
    @OperLog(module = "文档管理", action = "新增运维文档")
    public Result<Map<String, Object>> createDoc(
            @RequestParam("title") String title,
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "content", required = false) String content
    ) {
        return Result.ok(documentManageService.create(title, categoryId, file, content));
    }

    /** 编辑草稿/已驳回文档（仅本人或管理员/主管），内容变化时自动重新查重 */
    @PutMapping("/docs/{id}")
    @OperLog(module = "文档管理", action = "编辑运维文档")
    public Result<Map<String, Object>> updateDoc(
            @PathVariable("id") Long id,
            @RequestParam(value = "title", required = false) String title,
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "content", required = false) String content
    ) {
        return Result.ok(documentManageService.update(id, title, categoryId, file, content));
    }

    @DeleteMapping("/docs/{id}")
    @OperLog(module = "文档管理", action = "删除运维文档")
    public Result<Void> deleteDoc(@PathVariable("id") Long id) {
        documentManageService.delete(id);
        return Result.ok();
    }

    /** EasyExcel 导出文档清单 .xlsx（过滤条件与文档分页查询一致） */
    @GetMapping("/docs/export")
    @OperLog(module = "文档管理", action = "导出文档清单Excel")
    public void exportDocs(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "categoryId", required = false) Long categoryId,
            @RequestParam(value = "auditStatus", required = false) Integer auditStatus,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime,
            HttpServletResponse response
    ) throws IOException {
        List<OpsDocument> docs = documentManageService.listForExport(keyword, categoryId, auditStatus, startTime, endTime);
        Map<Long, String> categoryNames = new HashMap<>();
        categoryMapper.selectList(null).forEach(c -> categoryNames.put(c.getId(), c.getCategoryName()));
        Map<Integer, String> statusNames = Map.of(0, "草稿", 1, "待审核", 2, "已发布", 3, "已驳回");
        List<DocExportRow> rows = new ArrayList<>();
        for (OpsDocument doc : docs) {
            DocExportRow row = new DocExportRow();
            row.setDocId(doc.getId());
            row.setTitle(doc.getTitle());
            row.setCategoryName(categoryNames.getOrDefault(doc.getCategoryId(), "目录#" + doc.getCategoryId()));
            row.setSourceType(doc.getSourceType());
            row.setWordCount(doc.getWordCount());
            row.setAuditStatus(statusNames.getOrDefault(doc.getAuditStatus(), String.valueOf(doc.getAuditStatus())));
            row.setAuditRemark(doc.getAuditRemark());
            row.setSyncedToKb(doc.getSyncedToKb() != null && doc.getSyncedToKb() == 1 ? "已同步" : "未同步");
            row.setCreatedAt(doc.getCreatedAt() != null ? doc.getCreatedAt().toString().replace('T', ' ') : "");
            row.setUpdatedAt(doc.getUpdatedAt() != null ? doc.getUpdatedAt().toString().replace('T', ' ') : "");
            rows.add(row);
        }
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String fileName = URLEncoder.encode("运维文档清单", StandardCharsets.UTF_8).replaceAll("\\+", "%20");
        response.setHeader("Content-disposition", "attachment;filename*=utf-8''" + fileName + ".xlsx");
        EasyExcel.write(response.getOutputStream(), DocExportRow.class).sheet("文档清单").doWrite(rows);
    }

    /** 试解析上传的 .docx/.pdf/.md/.txt 返回纯文本，方便工作台/文档表单回显编辑 */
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
    public Result<OpsDocument> submitAudit(@PathVariable("id") Long id) {
        return Result.ok(documentManageService.submitAudit(id));
    }

    /** 运维主管审核文档（2-通过发布 / 3-驳回），勾选 syncToKb=true 时同步切片入安全知识库 */
    @PutMapping("/docs/{id}/audit")
    @RequireRole({"ADMIN", "OPS_LEAD"})
    @OperLog(module = "文档审核", action = "审核运维文档")
    public Result<OpsDocument> auditDoc(@PathVariable("id") Long id, @Valid @RequestBody AuditRequest req) {
        return Result.ok(documentManageService.audit(id, req.getAuditStatus(), req.getAuditRemark(), req.getSyncToKb()));
    }

    @Data
    public static class AuditRequest {
        @NotNull(message = "请选择审核结果")
        private Integer auditStatus;
        private String auditRemark;
        private Boolean syncToKb = true;
    }

    @Data
    public static class DocExportRow {
        @ExcelProperty("文档ID")
        private Long docId;
        @ExcelProperty("文档标题")
        private String title;
        @ExcelProperty("所属目录")
        private String categoryName;
        @ExcelProperty("来源")
        private String sourceType;
        @ExcelProperty("字数")
        private Integer wordCount;
        @ExcelProperty("审核状态")
        private String auditStatus;
        @ExcelProperty("审核意见")
        private String auditRemark;
        @ExcelProperty("知识库同步")
        private String syncedToKb;
        @ExcelProperty("创建时间")
        private String createdAt;
        @ExcelProperty("更新时间")
        private String updatedAt;
    }
}
