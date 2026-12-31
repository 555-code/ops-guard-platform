package com.opsguard.doc.service;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 同学 C：文档正文与 SimHash 特征提取共用的文本规范化工具。
 *
 * <p>负责去除 HTML 标签/实体与 Markdown 标记、统一空白，避免文档格式差异影响查重结果。</p>
 */
public final class TextNormalizer {

    private static final Pattern SCRIPT_STYLE = Pattern.compile("(?is)<(script|style)[^>]*>.*?</\\1>");
    private static final Pattern HTML_COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern HTML_TAG = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern MD_IMAGE = Pattern.compile("!\\[[^\\]]*]\\([^)]*\\)");
    private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]]*)]\\([^)]*\\)");
    private static final Pattern MD_CODE_FENCE = Pattern.compile("(?m)^\\s*(?:```|~~~)[^\\n]*$");
    private static final Pattern MD_HEADING = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s*");
    private static final Pattern MD_BLOCKQUOTE = Pattern.compile("(?m)^\\s*>+\\s?");
    private static final Pattern MD_LIST_MARKER = Pattern.compile("(?m)^\\s*(?:[-*+]|\\d+[.)])\\s+");
    private static final Pattern MD_HR = Pattern.compile("(?m)^\\s*(?:[-*_]\\s*){3,}$");
    private static final Pattern MD_EMPHASIS = Pattern.compile("[*_~`]+");
    private static final Pattern TABLE_PIPE = Pattern.compile("\\|");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");

    private TextNormalizer() {
    }

    /**
     * 去除 HTML/Markdown 标记但保留原始大小写与段落结构，用于入库正文展示与解析。
     */
    public static String stripMarkup(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String s = text.replace("\uFEFF", "");
        s = SCRIPT_STYLE.matcher(s).replaceAll(" ");
        s = HTML_COMMENT.matcher(s).replaceAll(" ");
        s = HTML_TAG.matcher(s).replaceAll(" ");
        s = s.replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&amp;", "&");
        s = MD_IMAGE.matcher(s).replaceAll(" ");
        s = MD_LINK.matcher(s).replaceAll("$1");
        s = MD_CODE_FENCE.matcher(s).replaceAll("");
        s = MD_HEADING.matcher(s).replaceAll("");
        s = MD_BLOCKQUOTE.matcher(s).replaceAll("");
        s = MD_LIST_MARKER.matcher(s).replaceAll("");
        s = MD_HR.matcher(s).replaceAll(" ");
        s = MD_EMPHASIS.matcher(s).replaceAll("");
        s = TABLE_PIPE.matcher(s).replaceAll(" ");
        s = CONTROL_CHARS.matcher(s).replaceAll("");
        return s;
    }

    /**
     * 合并多余空白与空行（保留段落分隔），用于存储与前端正文预览。
     */
    public static String normalizeWhitespace(String text) {
        if (text == null) {
            return "";
        }
        String s = text.replace("\r\n", "\n").replace('\r', '\n');
        s = s.replaceAll("[ \\t\\x0B\\f\\u00A0]+", " ");
        s = s.replaceAll(" *\\n *", "\n");
        s = s.replaceAll("\\n{3,}", "\n\n");
        return s.trim();
    }

    /**
     * 文档解析入库用：去标记 + 统一空白。
     */
    public static String normalize(String text) {
        return normalizeWhitespace(stripMarkup(text));
    }

    /**
     * SimHash 特征提取用：在去标记基础上转小写并把所有空白折叠为单空格。
     */
    public static String normalizeForFeatures(String text) {
        String s = normalizeWhitespace(stripMarkup(text))
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .trim();
        // Markdown/HTML 换行或标签会在中文词之间留下空格；对特征提取而言应还原为连续中文块
        return s.replaceAll("(?<=[\\u4e00-\\u9fa5])\\s+(?=[\\u4e00-\\u9fa5])", "");
    }
}
