package com.opsguard.rag.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.opsguard.common.config.OpsProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 同学 B 核心客户端：基于 JDK 原生 HttpClient 直连 OpenAI 兼容协议（Chat SSE + Embedding）
 * 特点：
 * 1) 配置 API Key 后直接流式调用真实大模型（如 DeepSeek / 通义千问 / OpenAI 兼容网关）
 * 2) 未配置 API Key 时自动启用基于真实检索依据（RAG Grounded）的演示流，保障离线答辩零翻车
 */
@Slf4j
@Service
public class LlmStreamClient {

    private static final Pattern SIMILARITY_PATTERN = Pattern.compile("最高相似度[：:]\\s*([0-9.]+)%");
    private static final Pattern ASSET_PATTERN = Pattern.compile("【识别设备台账】([^\\n]+)");
    private static final Pattern REF_LINE_PATTERN = Pattern.compile("^\\[(\\d+)]\\s+([^：:]+)[：:](.+)$", Pattern.MULTILINE);

    private final OpsProperties opsProperties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public LlmStreamClient(OpsProperties opsProperties, ObjectMapper objectMapper) {
        this.opsProperties = opsProperties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public boolean isChatConfigured() {
        String key = opsProperties.getLlm().getApiKey();
        return isUsableKey(key);
    }

    public boolean isEmbeddingConfigured() {
        String base = opsProperties.getLlm().getEmbeddingBaseUrl();
        String key = opsProperties.getLlm().getEmbeddingApiKey();
        return base != null && !base.isBlank() && isUsableKey(key);
    }

    private boolean isUsableKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String trimmed = key.trim().toLowerCase(Locale.ROOT);
        return !trimmed.startsWith("sk-xxx")
                && !trimmed.startsWith("sk-your")
                && !trimmed.contains("replace")
                && !trimmed.contains("your_api_key");
    }

    /** 对外暴露安全的引擎运行态信息（严禁返回任何密钥或敏感地址） */
    public Map<String, Object> getEngineStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("chatConfigured", isChatConfigured());
        status.put("embeddingConfigured", isEmbeddingConfigured());
        status.put("chatModel", opsProperties.getLlm().getChatModel());
        status.put("embeddingModel", opsProperties.getLlm().getEmbeddingModel());
        status.put("mode", isChatConfigured() ? "LIVE_LLM" : "RAG_GROUNDED_DEMO");
        return status;
    }

    /** 调用 OpenAI 兼容 /embeddings 生成语义向量；未配置或失败时返回 null（上层自动降级纯关键词检索） */
    public double[] embed(String text) {
        if (!isEmbeddingConfigured() || text == null || text.isBlank()) {
            return null;
        }
        try {
            String url = resolveEndpointUrl(opsProperties.getLlm().getEmbeddingBaseUrl(), "/embeddings");
            String payload = objectMapper.writeValueAsString(Map.of(
                    "model", opsProperties.getLlm().getEmbeddingModel(),
                    "input", text.length() > 2000 ? text.substring(0, 2000) : text
            ));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + opsProperties.getLlm().getEmbeddingApiKey().trim())
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.warn("Embedding 接口返回异常状态码 {}", response.statusCode());
                return null;
            }
            JsonNode vecNode = objectMapper.readTree(response.body()).path("data").path(0).path("embedding");
            if (!vecNode.isArray() || vecNode.isEmpty()) {
                return null;
            }
            double[] vec = new double[vecNode.size()];
            for (int i = 0; i < vecNode.size(); i++) {
                vec[i] = vecNode.get(i).asDouble();
            }
            return vec;
        } catch (Exception ex) {
            log.warn("调用 Embedding 接口失败，自动降级为关键词检索: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * 流式调用 OpenAI 兼容 /chat/completions
     *
     * @param messages 对话消息列表（role + content）
     * @param onDelta  每收到一个流式文本片段时的回调
     * @return 完整拼接后的回复文本
     */
    public String streamChat(List<Map<String, String>> messages, Consumer<String> onDelta) throws Exception {
        if (!isChatConfigured()) {
            return emitRagGroundedDemoStream(messages, onDelta);
        }

        String url = resolveEndpointUrl(opsProperties.getLlm().getBaseUrl(), "/chat/completions");
        Map<String, Object> bodyMap = new LinkedHashMap<>();
        bodyMap.put("model", opsProperties.getLlm().getChatModel());
        bodyMap.put("stream", true);
        bodyMap.put("temperature", 0.3);
        bodyMap.put("messages", messages);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(opsProperties.getLlm().getTimeoutSeconds()))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + opsProperties.getLlm().getApiKey().trim())
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(bodyMap), StandardCharsets.UTF_8))
                .build();

        HttpResponse<InputStream> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (Exception netEx) {
            log.warn("外部大模型网络连接异常，自动降级为本地 RAG 依据研判: {}", netEx.getMessage());
            return emitRagGroundedDemoStream(messages, onDelta, "外部大模型网络不可达，已自动降级为本地安全知识库混合检索研判");
        }
        if (response.statusCode() != 200) {
            String err = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
            String brief = err.length() > 160 ? err.substring(0, 160) + "..." : err;
            log.warn("外部大模型返回 HTTP {}，自动降级为本地 RAG 依据研判: {}", response.statusCode(), brief);
            return emitRagGroundedDemoStream(
                    messages,
                    onDelta,
                    "外部大模型接口返回 HTTP " + response.statusCode() + "（请检查 base-url / chat-model / api-key），已自动降级为本地安全知识库混合检索研判"
            );
        }

        StringBuilder full = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("data:")) {
                    continue;
                }
                String payload = line.substring(5).trim();
                if (payload.isEmpty() || "[DONE]".equals(payload)) {
                    continue;
                }
                JsonNode root = objectMapper.readTree(payload);
                JsonNode delta = root.path("choices").path(0).path("delta").path("content");
                if (delta.isTextual()) {
                    String piece = delta.asText();
                    if (!piece.isEmpty()) {
                        full.append(piece);
                        onDelta.accept(piece);
                    }
                }
            }
        }
        return full.toString();
    }

    /**
     * 未填写 LLM_API_KEY 时的 RAG 检索依据驱动演示流：
     * 自动解析真实召回的安全知识切片、设备台账与查重相似度，生成贴合当前场景的结构化研判与问答。
     */
    private String emitRagGroundedDemoStream(List<Map<String, String>> messages, Consumer<String> onDelta) throws InterruptedException {
        return emitRagGroundedDemoStream(messages, onDelta, null);
    }

    private String emitRagGroundedDemoStream(List<Map<String, String>> messages, Consumer<String> onDelta, String degradeReason) throws InterruptedException {
        String systemPrompt = messages.isEmpty() ? "" : messages.get(0).getOrDefault("content", "");
        String lastUserPrompt = messages.isEmpty() ? "" : messages.get(messages.size() - 1).getOrDefault("content", "");
        boolean isAnalysisReport = systemPrompt.contains("风险等级判定");

        String contextSource = isAnalysisReport ? lastUserPrompt : systemPrompt;
        List<String[]> refs = extractReferencedSnippets(contextSource);

        List<String> segments = isAnalysisReport
                ? buildGroundedAnalysisSegments(lastUserPrompt, refs, degradeReason)
                : buildGroundedQaSegments(lastUserPrompt, refs, degradeReason);

        StringBuilder full = new StringBuilder();
        for (String seg : segments) {
            full.append(seg);
            onDelta.accept(seg);
            Thread.sleep(75);
        }
        return full.toString();
    }

    private List<String> buildGroundedAnalysisSegments(String userPrompt, List<String[]> refs, String degradeReason) {
        String inferredLevel = inferDemoRiskLevel(userPrompt);
        String assetLine = extractFirstGroup(ASSET_PATTERN, userPrompt, "未匹配具体设备台账，已按通用网络与安全基线评估");
        String simText = extractFirstGroup(SIMILARITY_PATTERN, userPrompt, "0.00");

        List<String> segments = new ArrayList<>();
        if (degradeReason != null && !degradeReason.isBlank()) {
            segments.add("> **[智能体容错降级模式]** " + degradeReason + "。\n\n");
        } else {
            segments.add("> **[RAG 检索增强演示模式]** 当前未配置外部大模型 `ops.llm.api-key`，以下结论由本地混合检索命中的内部知识库与三源证据自动汇聚生成；配置密钥后将无缝切换真实大模型。\n\n");
        }
        segments.add("## 一、风险等级判定：" + inferredLevel + "\n\n");
        segments.add("## 二、综合研判依据\n");
        segments.add("- **文档查重联动**：SimHash + LSH 检出历史最高相似度 **" + simText + "%**"
                + (parseDoubleQuietly(simText) >= 80.0 ? "（已触发高相似复发预警，需排查前期是否仅临时止损未根治）。\n" : "（未触发重复预警，已自动入库建立 LSH 指纹索引）。\n"));
        segments.add("- **设备资产联动**：" + assetLine + "。\n");
        if (!refs.isEmpty()) {
            segments.add("- **安全知识库命中依据**：共召回 " + refs.size() + " 条内部规范/SOP，核心依据为 `[" + refs.get(0)[0] + "] " + refs.get(0)[1] + "`。\n\n");
        } else {
            segments.add("- **安全知识库命中依据**：当前知识库暂无高相关条目，已结合等保 2.0 通用安全运维基线研判。\n\n");
        }
        segments.add("## 三、推荐运维处置方案\n");
        if (!refs.isEmpty()) {
            int count = Math.min(2, refs.size());
            for (int i = 0; i < count; i++) {
                String snippet = refs.get(i)[2].trim();
                if (snippet.length() > 240) {
                    snippet = snippet.substring(0, 240) + "...";
                }
                segments.add((i + 1) + ". **依据《" + refs.get(i)[1] + "》执行排查与加固**：" + snippet + "\n");
            }
            segments.add((count + 1) + ". **闭环留痕**：建议点击上方「一键转风险处置单」，由运维主管指派责任工程师落实整改并验收归档。\n");
        } else {
            segments.add("1. **隔离与止损**：优先检查设备实时 CPU/会话表负载及异常端口流量，必要时先通过 ACL 或端口关闭止损。\n");
            segments.add("2. **安全基线复核**：关闭明文管理协议（Telnet/HTTP），核查 SSHv2 白名单与固件补丁版本。\n");
            segments.add("3. **工单闭环**：点击上方「一键转风险处置单」，由运维主管跟踪根治验收。\n");
        }
        return segments;
    }

    private List<String> buildGroundedQaSegments(String question, List<String[]> refs, String degradeReason) {
        List<String> segments = new ArrayList<>();
        if (degradeReason != null && !degradeReason.isBlank()) {
            segments.add("> **[智能体容错降级模式]** " + degradeReason + "。\n\n");
        } else {
            segments.add("> **[RAG 检索增强演示模式]** 已基于内部安全知识库混合检索结果整理如下可操作回复：\n\n");
        }
        if (refs.isEmpty()) {
            segments.add("### 排查建议\n");
            segments.add("当前知识库暂未命中与「" + (question.length() > 40 ? question.substring(0, 40) + "..." : question) + "」直接匹配的切片。\n\n");
            segments.add("1. 建议先在「知识切片管理」导入相关设备规范或应急 SOP 文档；\n");
            segments.add("2. 现场可优先使用只读命令采集 CPU/内存、接口状态与安全日志后再执行变更。\n");
            return segments;
        }
        segments.add("### 基于内部安全知识库的处置解答\n\n");
        int count = Math.min(3, refs.size());
        for (int i = 0; i < count; i++) {
            String[] ref = refs.get(i);
            String body = ref[2].trim();
            segments.add("**[" + ref[0] + "] " + ref[1] + "**\n\n");
            segments.add(body + "\n\n");
        }
        segments.add("如需针对特定设备型号进一步细化命令或生成工单，可继续追问或在上方选择对应设备型号标签。\n");
        return segments;
    }

    private String inferDemoRiskLevel(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (lower.contains("cve-2023-20198") || lower.contains("挖矿") || lower.contains("后门")
                || lower.contains("提权") || lower.contains("rce") || lower.contains("失陷")) {
            return "CRITICAL";
        }
        double sim = parseDoubleQuietly(extractFirstGroup(SIMILARITY_PATTERN, prompt, "0"));
        if (sim >= 81.25 || lower.contains("广播风暴") || lower.contains("环路") || lower.contains("ddos")
                || lower.contains("syn flood") || lower.contains("any-any") || lower.contains("暴力破解")
                || lower.contains("过期") || lower.contains("坏道") || lower.contains("弱团体字")) {
            return "HIGH";
        }
        if (lower.contains("衰减") || lower.contains("告警") || lower.contains("错包") || lower.contains("抖动")) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private List<String[]> extractReferencedSnippets(String text) {
        List<String[]> list = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return list;
        }
        Matcher m = REF_LINE_PATTERN.matcher(text);
        while (m.find()) {
            list.add(new String[]{m.group(1), m.group(2).trim(), m.group(3).trim()});
        }
        return list;
    }

    private String extractFirstGroup(Pattern pattern, String input, String fallback) {
        Matcher m = pattern.matcher(input);
        return m.find() ? m.group(1).trim() : fallback;
    }

    private double parseDoubleQuietly(String s) {
        try {
            return Double.parseDouble(s);
        } catch (Exception ex) {
            return 0.0;
        }
    }

    private String resolveEndpointUrl(String baseUrl, String suffix) {
        String clean = trimTrailingSlash(baseUrl == null ? "" : baseUrl.trim());
        if (clean.endsWith(suffix)) {
            return clean;
        }
        return clean + suffix;
    }

    private String trimTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
