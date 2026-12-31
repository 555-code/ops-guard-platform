package com.opsguard.plagiarism.controller;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.annotation.ExcelProperty;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.api.Result;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.log.OperLog;
import com.opsguard.common.security.LoginUser;
import com.opsguard.common.security.UserContext;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.plagiarism.entity.OpsPlagiarismRecord;
import com.opsguard.plagiarism.mapper.OpsPlagiarismRecordMapper;
import com.opsguard.plagiarism.service.SimHashLshService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.Data;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 查重报告记录查询、左右对比、重新查重与 EasyExcel 导出控制器（同学 C 负责）
 */
@RestController
@RequestMapping("/api/plagiarism")
public class PlagiarismController {

    private final OpsPlagiarismRecordMapper recordMapper;
    private final OpsDocumentMapper documentMapper;
    private final ObjectMapper objectMapper;
    private final SimHashLshService simHashLshService;

    public PlagiarismController(
            OpsPlagiarismRecordMapper recordMapper,
            OpsDocumentMapper documentMapper,
            ObjectMapper objectMapper,
            SimHashLshService simHashLshService
    ) {
        this.recordMapper = recordMapper;
        this.documentMapper = documentMapper;
        this.objectMapper = objectMapper;
        this.simHashLshService = simHashLshService;
    }

    @GetMapping("/records")
    public Result<Page<OpsPlagiarismRecord>> pageRecords(
            @RequestParam(value = "current", defaultValue = "1") long current,
            @RequestParam(value = "size", defaultValue = "10") long size,
            @RequestParam(value = "alertOnly", required = false) Integer alertOnly,
            @RequestParam(value = "docId", required = false) Long docId,
            @RequestParam(value = "keyword", required = false) String keyword
    ) {
        LambdaQueryWrapper<OpsPlagiarismRecord> wrapper = buildRecordWrapper(alertOnly, docId, keyword);
        return Result.ok(recordMapper.selectPage(
                new Page<>(Math.max(1, current), Math.max(1, Math.min(size, 100))), wrapper
        ));
    }

    /** 查重详情：返回被检文档正文 + Top-K 相似历史文档（含海明距离、相似度、摘要与正文预览），供 Vue 左右分栏对比 */
    @GetMapping("/records/{id}")
    public Result<Map<String, Object>> recordDetail(@PathVariable("id") Long id) {
        OpsPlagiarismRecord record = recordMapper.selectById(id);
        if (record == null) {
            throw new BizException(404, "未找到查重记录");
        }
        OpsDocument targetDoc = documentMapper.selectById(record.getDocId());
        // 查重报告记录按角色隔离：工程师仅能查看本人提交记录，管理员/主管可查看全部
        if (!isManager() && (targetDoc == null || !Objects.equals(targetDoc.getCreatorId(), requireUserId()))) {
            throw new BizException(403, "无权查看该查重记录");
        }
        List<SimHashLshService.MatchedDocItem> matched = parseMatched(record.getMatchedDocsJson());

        // 在保持 original matchedDocs JSON 结构兼容的基础上，补充对照文档的完整正文/字数/审核状态
        List<Map<String, Object>> enriched = new ArrayList<>();
        for (SimHashLshService.MatchedDocItem m : matched) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("docId", m.getDocId());
            item.put("title", m.getTitle());
            item.put("hammingDistance", m.getHammingDistance());
            item.put("similarity", m.getSimilarity());
            item.put("summary", m.getSummary());
            OpsDocument other = m.getDocId() == null ? null : documentMapper.selectById(m.getDocId());
            if (other != null) {
                String content = other.getPlainContent() == null ? "" : other.getPlainContent();
                item.put("docId", other.getId());
                item.put("title", other.getTitle());
                item.put("content", content);
                item.put("contentPreview", content.length() > 800 ? content.substring(0, 800) + "..." : content);
                item.put("wordCount", other.getWordCount());
                item.put("auditStatus", other.getAuditStatus());
            }
            enriched.add(item);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("record", record);
        data.put("document", targetDoc);
        data.put("matchedDocs", enriched);
        return Result.ok(data);
    }

    /** 对指定文档重新计算 SimHash 并生成新的查重记录 */
    @PostMapping("/check/{docId}")
    @OperLog(module = "文档查重", action = "重新执行SimHash查重")
    public Result<Map<String, Object>> recheck(@PathVariable("docId") Long docId) {
        OpsDocument doc = documentMapper.selectById(docId);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        if (!canAccessDoc(doc)) {
            throw new BizException(403, "无权对该文档执行查重");
        }
        return Result.ok(simHashLshService.recheck(docId));
    }

    /** EasyExcel 导出查重统计报表 .xlsx */
    @GetMapping("/export")
    @OperLog(module = "文档查重", action = "导出查重报告Excel")
    public void exportExcel(
            @RequestParam(value = "alertOnly", required = false) Integer alertOnly,
            @RequestParam(value = "keyword", required = false) String keyword,
            HttpServletResponse response
    ) throws IOException {
        LambdaQueryWrapper<OpsPlagiarismRecord> wrapper = buildRecordWrapper(alertOnly, null, keyword);
        wrapper.last("LIMIT 1000");
        List<OpsPlagiarismRecord> records = recordMapper.selectList(wrapper);
        Map<Long, OpsDocument> docMap = new HashMap<>();
        List<Long> docIds = records.stream().map(OpsPlagiarismRecord::getDocId).distinct().toList();
        if (!docIds.isEmpty()) {
            List<OpsDocument> docs = documentMapper.selectBatchIds(docIds);
            if (docs != null) {
                docs.forEach(d -> docMap.put(d.getId(), d));
            }
        }

        List<PlagiarismExportRow> rows = new ArrayList<>();
        for (OpsPlagiarismRecord r : records) {
            OpsDocument doc = docMap.get(r.getDocId());
            List<SimHashLshService.MatchedDocItem> matched = parseMatched(r.getMatchedDocsJson());
            PlagiarismExportRow row = new PlagiarismExportRow();
            row.setRecordId(r.getId());
            row.setDocId(r.getDocId());
            row.setDocTitle(doc != null ? doc.getTitle() : "文档#" + r.getDocId());
            row.setSimhashHex(r.getSimhashHex());
            row.setCandidateCount(r.getCandidateCount());
            row.setMinHammingDistance(r.getMinHammingDistance());
            row.setMaxSimilarity(r.getMaxSimilarity() != null ? r.getMaxSimilarity().toPlainString() + "%" : "0%");
            row.setAlertFlag(r.getIsDuplicateAlert() != null && r.getIsDuplicateAlert() == 1 ? "疑似重复预警" : "正常");
            row.setTopMatched(matched.isEmpty() ? "-" : matched.get(0).getTitle()
                    + " (" + matched.get(0).getSimilarity() + "%, 距离" + matched.get(0).getHammingDistance() + ")");
            row.setCostMs(r.getCostMs());
            row.setCreatedAt(r.getCreatedAt() != null ? r.getCreatedAt().toString().replace('T', ' ') : "");
            rows.add(row);
        }

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String fileName = URLEncoder.encode("运维文档查重报告", StandardCharsets.UTF_8).replaceAll("\\+", "%20");
        response.setHeader("Content-disposition", "attachment;filename*=utf-8''" + fileName + ".xlsx");
        EasyExcel.write(response.getOutputStream(), PlagiarismExportRow.class).sheet("查重统计").doWrite(rows);
    }

    private LambdaQueryWrapper<OpsPlagiarismRecord> buildRecordWrapper(Integer alertOnly, Long docId, String keyword) {
        LambdaQueryWrapper<OpsPlagiarismRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(alertOnly != null && alertOnly == 1, OpsPlagiarismRecord::getIsDuplicateAlert, 1)
                .eq(docId != null, OpsPlagiarismRecord::getDocId, docId);
        if (!isManager()) {
            Long userId = requireUserId();
            List<Long> ownDocIds = documentMapper.selectList(
                    new LambdaQueryWrapper<OpsDocument>()
                            .eq(OpsDocument::getCreatorId, userId)
                            .select(OpsDocument::getId)
            ).stream().map(OpsDocument::getId).toList();
            if (ownDocIds.isEmpty()) {
                wrapper.eq(OpsPlagiarismRecord::getId, -1L);
            } else {
                wrapper.in(OpsPlagiarismRecord::getDocId, ownDocIds);
            }
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            LambdaQueryWrapper<OpsDocument> docWrapper = new LambdaQueryWrapper<OpsDocument>()
                    .like(OpsDocument::getTitle, kw)
                    .select(OpsDocument::getId);
            if (!isManager()) {
                docWrapper.eq(OpsDocument::getCreatorId, requireUserId());
            }
            List<Long> matchedDocIds = documentMapper.selectList(docWrapper).stream().map(OpsDocument::getId).toList();
            if (matchedDocIds.isEmpty()) {
                wrapper.eq(OpsPlagiarismRecord::getId, -1L);
            } else {
                wrapper.in(OpsPlagiarismRecord::getDocId, matchedDocIds);
            }
        }
        wrapper.orderByDesc(OpsPlagiarismRecord::getId);
        return wrapper;
    }

    private boolean canAccessDoc(OpsDocument doc) {
        if (doc == null) {
            return true;
        }
        if (isManager()) {
            return true;
        }
        Long userId = requireUserId();
        return Objects.equals(doc.getCreatorId(), userId)
                || (doc.getAuditStatus() != null && doc.getAuditStatus() == 2);
    }

    private boolean isManager() {
        LoginUser user = UserContext.get();
        if (user == null || user.getRoles() == null) {
            return false;
        }
        return user.getRoles().contains("ADMIN") || user.getRoles().contains("OPS_LEAD");
    }

    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录，请先进行身份认证");
        }
        return userId;
    }

    private List<SimHashLshService.MatchedDocItem> parseMatched(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    @Data
    public static class PlagiarismExportRow {
        @ExcelProperty("记录ID")
        private Long recordId;
        @ExcelProperty("文档ID")
        private Long docId;
        @ExcelProperty("文档标题")
        private String docTitle;
        @ExcelProperty("SimHash指纹(16进制)")
        private String simhashHex;
        @ExcelProperty("LSH召回候选数")
        private Integer candidateCount;
        @ExcelProperty("最小海明距离")
        private Integer minHammingDistance;
        @ExcelProperty("最高相似度")
        private String maxSimilarity;
        @ExcelProperty("预警状态")
        private String alertFlag;
        @ExcelProperty("最相似文档")
        private String topMatched;
        @ExcelProperty("耗时(ms)")
        private Integer costMs;
        @ExcelProperty("检测时间")
        private String createdAt;
    }
}
