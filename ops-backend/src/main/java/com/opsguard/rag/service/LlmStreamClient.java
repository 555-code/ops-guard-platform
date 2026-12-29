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

/**
 * 同学 B 核心客户端：基于 JDK 原生 HttpClient 直连 OpenAI 兼容协议（Chat SSE + Embedding）
 * 特点：未配置 API Key 时自动进入清晰的联调流式演示模式，配置 Key 后即刻切换真实大模型。
 */
@Slf4j
@Service
public class LlmStreamClient {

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
        return key != null && !key.isBlank();
    }

    public boolean isEmbeddingConfigured() {
        String base = opsProperties.getLlm().getEmbeddingBaseUrl();
        String key = opsProperties.getLlm().getEmbeddingApiKey();
        return base != null && !base.isBlank() && key != null && !key.isBlank();
    }

    /** 调用 OpenAI 兼容 /embeddings 生成语义向量；未配置或失败时返回 null（上层自动降级纯关键词检索） */
    public double[] embed(String text) {
        if (!isEmbeddingConfigured() || text == null || text.isBlank()) {
            return null;
        }
        try {
            String url = trimTrailingSlash(opsProperties.getLlm().getEmbeddingBaseUrl()) + "/embeddings";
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
                log.warn("Embedding 接口返回异常状态码 {}: {}", response.statusCode(), response.body());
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
            return emitStubStream(messages, onDelta);
        }

        String url = trimTrailingSlash(opsProperties.getLlm().getBaseUrl()) + "/chat/completions";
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

        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            String err = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
            throw new IllegalStateException("大模型接口调用失败 (HTTP " + response.statusCode() + "): " + err);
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

    /** 未填写 LLM_API_KEY 时的骨架联调流式演示输出，便于三人第一天打通 SSE 链路 */
    private String emitStubStream(List<Map<String, String>> messages, Consumer<String> onDelta) throws InterruptedException {
        String lastUserPrompt = messages.isEmpty() ? "" : messages.get(messages.size() - 1).getOrDefault("content", "");
        boolean isFollowUp = messages.size() > 2;

        List<String> segments = isFollowUp
                ? List.of(
                        "> **[骨架联调模式]** 当前尚未在 `application-local.yml` 中配置 `ops.llm.api-key`，已自动返回结构化流式示例。\n\n",
                        "### 追问排查建议\n",
                        "针对你的进一步问题，建议按以下步骤在带外管理口或控制台执行只读排查：\n",
                        "1. 检查设备 CPU 与内存实时负载：`display cpu-usage` / `display memory-usage`\n",
                        "2. 核对接口错包、环路保护与 STP 状态：`display stp brief` 与 `display interface brief`\n",
                        "3. 留存最近 200 条安全与系统日志，确认是否存在异常源 IP 频繁尝试登录。\n"
                )
                : List.of(
                        "> **[骨架联调模式]** 尚未配置大模型 API Key（填入 `ops.llm.api-key` 后自动切换真实大模型）。\n\n",
                        "## 一、风险等级判定：HIGH\n\n",
                        "## 二、综合研判依据\n",
                        "- **文档查重联动**：已结合 SimHash + LSH 检索到的历史相似故障上下文进行复发模式比对。\n",
                        "- **设备资产联动**：已关联细粒度图像识别确认后的设备台账固件版本与历史已知脆弱点。\n",
                        "- **输入内容摘要**：" + (lastUserPrompt.length() > 80 ? lastUserPrompt.substring(0, 80).replace("\n", " ") + "..." : lastUserPrompt) + "\n\n",
                        "## 三、推荐运维处置方案\n",
                        "1. **隔离与止损**：优先核查异常端口广播流量与安全策略放通范围，必要时启用端口风暴抑制。\n",
                        "2. **安全基线核查**：关闭明文管理协议（Telnet），校验 SSH/SNMP 访问控制白名单。\n",
                        "3. **工单闭环**：建议点击右上角「一键转风险处置单」，由运维主管分派专人跟进并留档复盘。\n"
                );

        StringBuilder full = new StringBuilder();
        for (String seg : segments) {
            full.append(seg);
            onDelta.accept(seg);
            Thread.sleep(120);
        }
        return full.toString();
    }

    private String trimTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
