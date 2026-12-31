package com.opsguard.doc.service;

import com.opsguard.common.config.OpsProperties;
import com.opsguard.common.exception.BizException;
import com.opsguard.common.storage.FileStorageService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 同学 C：多格式文档解析（docx/pdf/md/txt）与正文预处理单元测试。
 */
class DocumentParserServiceTest {

    private final DocumentParserService parserService = new DocumentParserService(
            new FileStorageService(new OpsProperties())
    );

    @Test
    void extractsMarkdownAndRemovesMarkupAndExtraWhitespace() {
        String md = "# 交换机巡检记录\n\n**华为 S5735** 发现 [广播风暴](http://example.com)，\n\n\n\n处置完成。\n";
        MockMultipartFile file = new MockMultipartFile(
                "file", "巡检.md", "text/markdown", md.getBytes(StandardCharsets.UTF_8));
        String text = parserService.extractPlainText(file);
        assertTrue(text.contains("交换机巡检记录"));
        assertTrue(text.contains("华为 S5735"));
        assertTrue(text.contains("广播风暴"));
        assertFalse(text.contains("#"));
        assertFalse(text.contains("**"));
        assertFalse(text.contains("http://example.com"));
        assertFalse(text.contains("\n\n\n"));
    }

    @Test
    void extractsTxtAndFallsBackForGbkEncoding() {
        String gbkText = "核心交换机 S5735 端口巡检一切正常";
        byte[] gbk = gbkText.getBytes(Charset.forName("GB18030"));
        MockMultipartFile file = new MockMultipartFile("file", "巡检.txt", "text/plain", gbk);
        assertEquals(gbkText, parserService.extractPlainText(file));
    }

    @Test
    void extractsDocxWithPoi() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XWPFDocument doc = new XWPFDocument()) {
            doc.createParagraph().createRun().setText("华为 CloudEngine S5735 交换机故障复盘");
            doc.write(out);
        }
        MockMultipartFile file = new MockMultipartFile(
                "file", "复盘.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", out.toByteArray());
        String text = parserService.extractPlainText(file);
        assertTrue(text.contains("华为 CloudEngine S5735 交换机故障复盘"));
    }

    @Test
    void extractsPdfWithPdfBox() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("Switch CPU usage 96 percent");
                cs.endText();
            }
            doc.save(out);
        }
        MockMultipartFile file = new MockMultipartFile(
                "file", "report.pdf", "application/pdf", out.toByteArray());
        String text = parserService.extractPlainText(file);
        assertTrue(text.contains("Switch CPU usage 96 percent"));
    }

    @Test
    void rejectsUnsupportedOrEmptyDocuments() {
        MockMultipartFile oldDoc = new MockMultipartFile(
                "file", "legacy.doc", "application/msword", "hello".getBytes(StandardCharsets.UTF_8));
        BizException ex = assertThrows(BizException.class, () -> parserService.extractPlainText(oldDoc));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("不支持的文档格式"));

        MockMultipartFile empty = new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]);
        assertThrows(BizException.class, () -> parserService.extractPlainText(empty));

        MockMultipartFile blank = new MockMultipartFile(
                "file", "blank.md", "text/markdown", "   \n# \n".getBytes(StandardCharsets.UTF_8));
        assertThrows(BizException.class, () -> parserService.extractPlainText(blank));
    }
}
