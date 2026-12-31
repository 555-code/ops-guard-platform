package com.opsguard.doc.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.security.LoginUser;
import com.opsguard.common.security.UserContext;
import com.opsguard.common.storage.FileStorageService;
import com.opsguard.doc.entity.OpsDocCategory;
import com.opsguard.doc.entity.OpsDocument;
import com.opsguard.doc.mapper.OpsDocCategoryMapper;
import com.opsguard.doc.mapper.OpsDocumentMapper;
import com.opsguard.plagiarism.entity.OpsPlagiarismRecord;
import com.opsguard.plagiarism.entity.OpsSimhashIndex;
import com.opsguard.plagiarism.mapper.OpsPlagiarismRecordMapper;
import com.opsguard.plagiarism.mapper.OpsSimhashIndexMapper;
import com.opsguard.plagiarism.service.SimHashLshService;
import com.opsguard.rag.entity.OpsAnalysisTask;
import com.opsguard.rag.mapper.OpsAnalysisTaskMapper;
import com.opsguard.rag.service.HybridRagService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * 同学 C：运维文档管理服务。
 *
 * <p>覆盖文档新增（文件上传/在线录入）、编辑本人草稿、删除草稿、提交审核、
 * 主管审核发布/驳回与同步知识库，并在文档内容变化后自动重建 SimHash+LSH 索引与查重记录。</p>
 */
@Service
public class DocumentManageService {

    private static final DateTimeFormatter FMT_DATETIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FMT_ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter FMT_ISO_MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    private static final DateTimeFormatter FMT_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final OpsDocumentMapper documentMapper;
    private final OpsDocCategoryMapper categoryMapper;
    private final DocumentParserService parserService;
    private final FileStorageService fileStorageService;
    private final SimHashLshService simHashLshService;
    private final OpsSimhashIndexMapper simhashIndexMapper;
    private final OpsPlagiarismRecordMapper plagiarismRecordMapper;
    private final OpsAnalysisTaskMapper analysisTaskMapper;
    private final HybridRagService hybridRagService;

    public DocumentManageService(
            OpsDocumentMapper documentMapper,
            OpsDocCategoryMapper categoryMapper,
            DocumentParserService parserService,
            FileStorageService fileStorageService,
            SimHashLshService simHashLshService,
            OpsSimhashIndexMapper simhashIndexMapper,
            OpsPlagiarismRecordMapper plagiarismRecordMapper,
            OpsAnalysisTaskMapper analysisTaskMapper,
            HybridRagService hybridRagService
    ) {
        this.documentMapper = documentMapper;
        this.categoryMapper = categoryMapper;
        this.parserService = parserService;
        this.fileStorageService = fileStorageService;
        this.simHashLshService = simHashLshService;
        this.simhashIndexMapper = simhashIndexMapper;
        this.plagiarismRecordMapper = plagiarismRecordMapper;
        this.analysisTaskMapper = analysisTaskMapper;
        this.hybridRagService = hybridRagService;
    }

    /**
     * 文档分页查询：关键词（标题/正文）、目录（含子目录）、审核状态、创建时间范围。
     * 工程师仅能看到已发布文档与本人创建的文档；管理员/主管可见全部。
     */
    public Page<OpsDocument> page(
            long current,
            long size,
            String keyword,
            Long categoryId,
            Integer auditStatus,
            Integer creatorId,
            String startTime,
            String endTime
    ) {
        LambdaQueryWrapper<OpsDocument> wrapper = buildQueryWrapper(keyword, categoryId, auditStatus, creatorId, startTime, endTime);
        return documentMapper.selectPage(new Page<>(Math.max(1, current), Math.max(1, Math.min(size, 100))), wrapper);
    }

    /** 文档清单导出用（最多 5000 条，过滤条件与分页查询一致）。 */
    public List<OpsDocument> listForExport(
            String keyword,
            Long categoryId,
            Integer auditStatus,
            String startTime,
            String endTime
    ) {
        LambdaQueryWrapper<OpsDocument> wrapper = buildQueryWrapper(keyword, categoryId, auditStatus, null, startTime, endTime);
        wrapper.last("LIMIT 5000");
        return documentMapper.selectList(wrapper);
    }

    private LambdaQueryWrapper<OpsDocument> buildQueryWrapper(
            String keyword,
            Long categoryId,
            Integer auditStatus,
            Integer creatorId,
            String startTime,
            String endTime
    ) {
        LambdaQueryWrapper<OpsDocument> wrapper = new LambdaQueryWrapper<>();
        if (!isManager()) {
            Long userId = requireUserId();
            wrapper.and(w -> w.eq(OpsDocument::getAuditStatus, 2).or().eq(OpsDocument::getCreatorId, userId));
        }
        if (creatorId != null) {
            wrapper.eq(OpsDocument::getCreatorId, creatorId);
        }
        if (categoryId != null) {
            wrapper.in(OpsDocument::getCategoryId, collectCategoryIds(categoryId));
        }
        if (auditStatus != null) {
            wrapper.eq(OpsDocument::getAuditStatus, auditStatus);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(OpsDocument::getTitle, kw).or().like(OpsDocument::getPlainContent, kw));
        }
        LocalDateTime start = parseTime(startTime, false);
        LocalDateTime end = parseTime(endTime, true);
        wrapper.ge(start != null, OpsDocument::getCreatedAt, start)
                .le(end != null, OpsDocument::getCreatedAt, end)
                .orderByDesc(OpsDocument::getId);
        return wrapper;
    }

    public OpsDocument getVisible(Long id) {
        OpsDocument doc = documentMapper.selectById(id);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        if (!canView(doc)) {
            throw new BizException(403, "无权查看该文档");
        }
        return doc;
    }

    /**
     * 新建文档草稿（上传 .docx/.pdf/.md/.txt 或在线录入正文），并立即计算 SimHash + LSH 索引。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(String title, Long categoryId, MultipartFile file, String manualContent) {
        String cleanTitle = requireTitle(title);
        Long catId = resolveCategoryId(categoryId);
        NewContent content = prepareContent(file, manualContent, true);

        OpsDocument doc = new OpsDocument();
        doc.setTitle(cleanTitle);
        doc.setCategoryId(catId);
        doc.setSourceType(content.sourceType);
        doc.setFileName(content.fileName);
        doc.setFileType(content.fileType);
        doc.setFilePath(content.filePath);
        doc.setPlainContent(content.plainContent);
        doc.setWordCount(content.plainContent.length());
        doc.setAuditStatus(0);
        doc.setSyncedToKb(0);
        doc.setCreatorId(requireUserId());
        documentMapper.insert(doc);

        Map<String, Object> plag = simHashLshService.checkAndIndex(null, doc);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("document", documentMapper.selectById(doc.getId()));
        result.put("plagiarism", plag);
        return result;
    }

    /**
     * 编辑草稿/被驳回文档（仅本人或管理员/主管），可修改标题、目录、正文或替换上传文件。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(Long id, String title, Long categoryId, MultipartFile file, String manualContent) {
        OpsDocument existing = documentMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "文档不存在");
        }
        requireEditable(existing);

        String cleanTitle = title == null ? existing.getTitle() : requireTitle(title);
        Long catId = categoryId == null ? existing.getCategoryId() : resolveCategoryId(categoryId);
        boolean contentChanged = false;

        String plainContent = existing.getPlainContent();
        String sourceType = existing.getSourceType();
        String fileName = existing.getFileName();
        String fileType = existing.getFileType();
        String filePath = existing.getFilePath();

        if (file != null && !file.isEmpty()) {
            String parsed = parserService.extractPlainText(file);
            plainContent = parsed;
            sourceType = "UPLOAD";
            filePath = fileStorageService.saveDocument(file);
            fileName = file.getOriginalFilename();
            fileType = fileStorageService.extractExtension(fileName);
            contentChanged = true;
        } else if (manualContent != null) {
            String normalized = parserService.normalizeText(manualContent);
            if (normalized.isBlank()) {
                throw new BizException(400, "文档正文不能为空");
            }
            if (!normalized.equals(existing.getPlainContent())) {
                contentChanged = true;
            }
            plainContent = normalized;
        }

        LambdaUpdateWrapper<OpsDocument> update = new LambdaUpdateWrapper<OpsDocument>()
                .eq(OpsDocument::getId, id)
                .set(OpsDocument::getTitle, cleanTitle)
                .set(OpsDocument::getCategoryId, catId)
                .set(OpsDocument::getSourceType, sourceType)
                .set(OpsDocument::getFileName, fileName)
                .set(OpsDocument::getFileType, fileType)
                .set(OpsDocument::getFilePath, filePath)
                .set(OpsDocument::getPlainContent, plainContent)
                .set(OpsDocument::getWordCount, plainContent == null ? 0 : plainContent.length())
                .set(OpsDocument::getAuditStatus, 0)
                .set(OpsDocument::getAuditorId, null)
                .set(OpsDocument::getAuditRemark, null)
                .set(OpsDocument::getAuditedAt, null)
                .set(OpsDocument::getSyncedToKb, 0)
                .set(OpsDocument::getUpdatedAt, LocalDateTime.now());
        documentMapper.update(null, update);

        OpsDocument updated = documentMapper.selectById(id);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("document", updated);
        if (contentChanged) {
            result.put("plagiarism", simHashLshService.checkAndIndex(null, updated));
        } else {
            result.put("plagiarism", null);
        }
        return result;
    }

    /** 删除草稿/被驳回文档（仅本人或管理员/主管），同时清理其 SimHash 索引与查重记录。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        OpsDocument existing = documentMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "文档不存在");
        }
        if (!isManager() && !Objects.equals(existing.getCreatorId(), requireUserId())) {
            throw new BizException(403, "只能删除本人创建的文档");
        }
        Integer status = existing.getAuditStatus();
        if (status != null && status != 0 && status != 3) {
            throw new BizException(400, "仅草稿或已驳回文档允许删除");
        }
        Long taskCount = analysisTaskMapper.selectCount(
                new LambdaQueryWrapper<OpsAnalysisTask>().eq(OpsAnalysisTask::getDocId, id)
        );
        if (taskCount != null && taskCount > 0) {
            throw new BizException(400, "该文档已关联智能分析任务，不允许删除");
        }
        simhashIndexMapper.delete(new LambdaQueryWrapper<OpsSimhashIndex>().eq(OpsSimhashIndex::getDocId, id));
        plagiarismRecordMapper.delete(new LambdaQueryWrapper<OpsPlagiarismRecord>().eq(OpsPlagiarismRecord::getDocId, id));
        documentMapper.deleteById(id);
    }

    /** 提交文档审核：草稿/已驳回 -> 待审核。 */
    @Transactional(rollbackFor = Exception.class)
    public OpsDocument submitAudit(Long id) {
        OpsDocument doc = documentMapper.selectById(id);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        if (!isManager() && !Objects.equals(doc.getCreatorId(), requireUserId())) {
            throw new BizException(403, "只能提交本人创建的文档");
        }
        if (doc.getAuditStatus() == null || (doc.getAuditStatus() != 0 && doc.getAuditStatus() != 3)) {
            throw new BizException(400, "仅草稿或已驳回文档可提交审核");
        }
        if (doc.getPlainContent() == null || doc.getPlainContent().isBlank()) {
            throw new BizException(400, "文档正文为空，无法提交审核");
        }
        LambdaUpdateWrapper<OpsDocument> update = new LambdaUpdateWrapper<OpsDocument>()
                .eq(OpsDocument::getId, id)
                .set(OpsDocument::getAuditStatus, 1)
                .set(OpsDocument::getAuditorId, null)
                .set(OpsDocument::getAuditRemark, null)
                .set(OpsDocument::getAuditedAt, null)
                .set(OpsDocument::getUpdatedAt, LocalDateTime.now());
        documentMapper.update(null, update);
        return documentMapper.selectById(id);
    }

    /** 运维主管审核：2-通过发布 / 3-驳回；通过时可选同步切片入安全知识库。 */
    @Transactional(rollbackFor = Exception.class)
    public OpsDocument audit(Long id, Integer auditStatus, String auditRemark, Boolean syncToKb) {
        OpsDocument doc = documentMapper.selectById(id);
        if (doc == null) {
            throw new BizException(404, "文档不存在");
        }
        if (auditStatus == null || (auditStatus != 2 && auditStatus != 3)) {
            throw new BizException(400, "审核状态仅支持 2(发布) 或 3(驳回)");
        }
        if (doc.getAuditStatus() == null || doc.getAuditStatus() != 1) {
            throw new BizException(400, "仅待审核状态的文档允许审核");
        }
        if (auditStatus == 3 && (auditRemark == null || auditRemark.isBlank())) {
            throw new BizException(400, "驳回文档时请填写审核意见");
        }
        boolean synced = false;
        if (auditStatus == 2 && Boolean.TRUE.equals(syncToKb)) {
            hybridRagService.ingestDocumentToKb(doc, null);
            synced = true;
        }
        doc.setAuditStatus(auditStatus);
        doc.setAuditorId(requireUserId());
        doc.setAuditRemark(auditRemark == null ? null : auditRemark.trim());
        doc.setAuditedAt(LocalDateTime.now());
        doc.setSyncedToKb(synced ? 1 : 0);
        documentMapper.updateById(doc);
        return documentMapper.selectById(id);
    }

    private NewContent prepareContent(MultipartFile file, String manualContent, boolean allowFile) {
        NewContent content = new NewContent();
        if (allowFile && file != null && !file.isEmpty()) {
            // 先解析再保存文件，避免解析失败时留下孤儿文件
            String plain = parserService.extractPlainText(file);
            String path = fileStorageService.saveDocument(file);
            content.plainContent = plain;
            content.sourceType = "UPLOAD";
            content.fileName = file.getOriginalFilename();
            content.fileType = fileStorageService.extractExtension(content.fileName);
            content.filePath = path;
            return content;
        }
        if (manualContent != null && !manualContent.isBlank()) {
            String plain = parserService.normalizeText(manualContent);
            if (plain.isBlank()) {
                throw new BizException(400, "文档正文不能为空");
            }
            content.plainContent = plain;
            content.sourceType = "MANUAL";
            return content;
        }
        throw new BizException(400, "请上传运维文档文件或在线录入文档正文");
    }

    private String requireTitle(String title) {
        if (title == null || title.isBlank()) {
            throw new BizException(400, "文档标题不能为空");
        }
        String clean = title.trim();
        if (clean.length() > 200) {
            throw new BizException(400, "文档标题长度不能超过 200 个字符");
        }
        return clean;
    }

    private Long resolveCategoryId(Long categoryId) {
        Long catId = categoryId == null ? 1L : categoryId;
        OpsDocCategory category = categoryMapper.selectById(catId);
        if (category == null) {
            throw new BizException(400, "所属文档目录不存在");
        }
        return catId;
    }

    private List<Long> collectCategoryIds(Long rootId) {
        List<OpsDocCategory> all = categoryMapper.selectList(null);
        Map<Long, List<OpsDocCategory>> childrenMap = new HashMap<>();
        for (OpsDocCategory c : all) {
            Long pid = c.getParentId() == null ? 0L : c.getParentId();
            childrenMap.computeIfAbsent(pid, k -> new ArrayList<>()).add(c);
        }
        Set<Long> result = new LinkedHashSet<>();
        Deque<Long> stack = new ArrayDeque<>();
        stack.push(rootId);
        while (!stack.isEmpty()) {
            Long currentId = stack.pop();
            if (!result.add(currentId)) {
                continue;
            }
            for (OpsDocCategory child : childrenMap.getOrDefault(currentId, List.of())) {
                stack.push(child.getId());
            }
        }
        return new ArrayList<>(result);
    }

    private LocalDateTime parseTime(String raw, boolean endOfDay) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            if (value.length() == 10) {
                LocalDateTime date = LocalDateTime.parse(value + (endOfDay ? "T23:59:59" : "T00:00:00"));
                return date;
            }
            if (value.contains("T")) {
                try {
                    return LocalDateTime.parse(value, FMT_ISO_MILLIS);
                } catch (DateTimeParseException ignored) {
                    return LocalDateTime.parse(value, FMT_ISO);
                }
            }
            return LocalDateTime.parse(value, FMT_DATETIME);
        } catch (DateTimeParseException ex) {
            throw new BizException(400, "时间格式不正确，请使用 yyyy-MM-dd HH:mm:ss");
        }
    }

    private boolean canView(OpsDocument doc) {
        if (isManager()) {
            return true;
        }
        Long userId = requireUserId();
        return Objects.equals(doc.getCreatorId(), userId)
                || (doc.getAuditStatus() != null && doc.getAuditStatus() == 2);
    }

    private void requireEditable(OpsDocument doc) {
        if (!isManager() && !Objects.equals(doc.getCreatorId(), requireUserId())) {
            throw new BizException(403, "只能编辑本人创建的文档");
        }
        Integer status = doc.getAuditStatus();
        if (status == null || (status != 0 && status != 3)) {
            throw new BizException(400, "仅草稿或已驳回文档允许编辑，已提交审核/已发布文档不可修改");
        }
    }

    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录，请先进行身份认证");
        }
        return userId;
    }

    private boolean isManager() {
        LoginUser user = UserContext.get();
        if (user == null || user.getRoles() == null) {
            return false;
        }
        return user.getRoles().contains("ADMIN") || user.getRoles().contains("OPS_LEAD");
    }

    private static class NewContent {
        private String plainContent;
        private String sourceType;
        private String fileName;
        private String fileType;
        private String filePath;
    }
}
