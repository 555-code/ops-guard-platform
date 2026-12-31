package com.opsguard.doc.service;

import com.opsguard.common.exception.BizException;
import com.opsguard.common.storage.FileStorageService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 同学 C 负责：多格式运维文档纯文本提取服务（支持 .docx / .pdf / .md / .txt）。
 *
 * <p>提取后统一去除 HTML/Markdown 标记与多余空白，输出可供 SimHash 查重与 RAG 使用的纯文本。</p>
 */
@Service
public class DocumentParserService {

    private static final Charset GB18030 = Charset.forName("GB18030");

    private final FileStorageService fileStorageService;

    public DocumentParserService(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    public String extractPlainText(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException("上传文档不能为空");
        }
        String ext = fileStorageService.extractExtension(file.getOriginalFilename());
        try {
            String raw = switch (ext) {
                case "txt", "md" -> decodeText(file.getBytes());
                case "docx" -> extractDocx(file.getInputStream());
                case "pdf" -> extractPdf(file.getBytes());
                default -> throw new BizException("不支持的文档格式: ." + ext + "（支持 docx/pdf/md/txt）");
            };
            String normalized = normalizeText(raw);
            if (normalized.isBlank()) {
                throw new BizException(400, "未能从文档中提取到有效文本，请确认文件内容不为空或非扫描图片版 PDF");
            }
            return normalized;
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(400, "解析文档正文失败，请检查文件是否损坏: " + ex.getMessage());
        }
    }

    private String extractDocx(InputStream inputStream) throws IOException {
        try (XWPFDocument doc = new XWPFDocument(inputStream);
             XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
            return extractor.getText();
        }
    }

    private String extractPdf(byte[] bytes) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setLineSeparator("\n");
            return stripper.getText(pdf);
        }
    }

    /**
     * 纯文本解码：优先 UTF-8（自动去除 BOM），出现大量替换字符时回退 GB18030。
     */
    private String decodeText(byte[] bytes) {
        int offset = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            offset = 3;
        }
        String utf8 = new String(bytes, offset, bytes.length - offset, StandardCharsets.UTF_8);
        if (utf8.indexOf('\uFFFD') >= 0) {
            String gbk = new String(bytes, GB18030);
            if (gbk.indexOf('\uFFFD') < 0) {
                return gbk;
            }
        }
        return utf8;
    }

    /**
     * 文本规范化：去除 HTML/Markdown 标记、合并多余空白与空行。
     */
    public String normalizeText(String text) {
        return TextNormalizer.normalize(text);
    }
}
