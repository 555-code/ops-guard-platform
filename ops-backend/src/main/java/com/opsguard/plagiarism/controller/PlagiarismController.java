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
 * 查重报告记录查询、左右对比与 EasyExcel 导出控制器（同学 C 负责）
 */
@RestController
@RequestMapping("/api/plagiarism")
public class PlagiarismController {

    private final OpsPlagiarismRecordMapper recordMapper;
    private final OpsDocumentMapper documentMapper;
    private final ObjectMapper objectMapper;

    public PlagiarismController(
            OpsPlagiarismRecordMapper recordMapper,
            OpsDocumentMapper documentMapper,
            ObjectMapper objectMapper
    ) {
        this.recordMapper = recordMapper;
        this.documentMapper = documentMapper;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/records")
    public Result<Page<OpsPlagiarismRecord>> pageRecords(
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "10") long size,
            @RequestParam(required = false) Integer alertOnly
    ) {
        LambdaQueryWrapper<OpsPlagiarismRecord> wrapper = new LambdaQueryWrapper<OpsPlagiarismRecord>()
                .eq(alertOnly != null && alertOnly == 1, OpsPlagiarismRecord::getIsDuplicateAlert, 1)
                .orderByDesc(OpsPlagiarismRecord::getId);
        return Result.ok(recordMapper.selectPage(new Page<>(current, size), wrapper));
    }

    /** 查重详情：返回被检文档正文 + Top-K 相似历史文档列表与正文预览，供 Vue 左右对比 */
    @GetMapping("/records/{id}")
    public Result<Map<String, Object>> recordDetail(@PathVariable Long id) {
        OpsPlagiarismRecord record = recordMapper.selectById(id);
        if (record == null) {
            throw new BizException(404, "未找到查重记录");
        }
        OpsDocument targetDoc = documentMapper.selectById(record.getDocId());
        List<SimHashLshService.MatchedDocItem> matched = parseMatched(record.getMatchedDocsJson());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("record", record);
        data.put("document", targetDoc);
        data.put("matchedDocs", matched);
        return Result.ok(data);
    }

    /** EasyExcel 导出查重统计报表 .xlsx */
    @GetMapping("/export")
    @OperLog(module = "文档查重", action = "导出查重报告Excel")
    public void exportExcel(HttpServletResponse response) throws IOException {
        List<OpsPlagiarismRecord> records = recordMapper.selectList(
                new LambdaQueryWrapper<OpsPlagiarismRecord>().orderByDesc(OpsPlagiarismRecord::getId).last("LIMIT 1000")
        );
        Map<Long, String> docTitleMap = new HashMap<>();
        List<Long> docIds = records.stream().map(OpsPlagiarismRecord::getDocId).distinct().toList();
        if (!docIds.isEmpty()) {
            documentMapper.selectBatchIds(docIds).forEach(d -> docTitleMap.put(d.getId(), d.getTitle()));
        }

        List<PlagiarismExportRow> rows = new ArrayList<>();
        for (OpsPlagiarismRecord r : records) {
            PlagiarismExportRow row = new PlagiarismExportRow();
            row.setRecordId(r.getId());
            row.setDocTitle(docTitleMap.getOrDefault(r.getDocId(), "文档#" + r.getDocId()));
            row.setSimhashHex(r.getSimhashHex());
            row.setMinHammingDistance(r.getMinHammingDistance());
            row.setMaxSimilarity(r.getMaxSimilarity() != null ? r.getMaxSimilarity().toPlainString() + "%" : "0%");
            row.setAlertFlag(r.getIsDuplicateAlert() != null && r.getIsDuplicateAlert() == 1 ? "疑似重复预警" : "正常");
            row.setCreatedAt(r.getCreatedAt() != null ? r.getCreatedAt().toString().replace('T', ' ') : "");
            rows.add(row);
        }

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String fileName = URLEncoder.encode("运维文档查重报告", StandardCharsets.UTF_8).replaceAll("\\+", "%20");
        response.setHeader("Content-disposition", "attachment;filename*=utf-8''" + fileName + ".xlsx");
        EasyExcel.write(response.getOutputStream(), PlagiarismExportRow.class).sheet("查重统计").doWrite(rows);
    }

    private List<SimHashLshService.MatchedDocItem> parseMatched(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    @Data
    public static class PlagiarismExportRow {
        @ExcelProperty("记录ID")
        private Long recordId;
        @ExcelProperty("文档标题")
        private String docTitle;
        @ExcelProperty("SimHash指纹(16进制)")
        private String simhashHex;
        @ExcelProperty("最小海明距离")
        private Integer minHammingDistance;
        @ExcelProperty("最高相似度")
        private String maxSimilarity;
        @ExcelProperty("预警状态")
        private String alertFlag;
        @ExcelProperty("检测时间")
        private String createdAt;
    }
}
