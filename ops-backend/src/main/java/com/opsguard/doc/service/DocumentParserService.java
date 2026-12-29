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
import java.nio.charset.StandardCharsets;

/**
 * 同学 C 负责：多格式运维文档纯文本提取服务（支持 .docx / .pdf / .md / .txt）
 */
@Service
public class DocumentParserService {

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
                case "txt", "md" -> new String(file.getBytes(), StandardCharsets.UTF_8);
                case "docx" -> extractDocx(file.getInputStream());
                case "pdf" -> extractPdf(file.getBytes());
                default -> throw new BizException("不支持的文档格式: ." + ext + "（支持 docx/pdf/md/txt）");
            };
            return normalizeText(raw);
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
            return stripper.getText(pdf);
        }
    }

    public String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n")
                .replaceAll("[ \\t\\x0B\\f]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }
}
