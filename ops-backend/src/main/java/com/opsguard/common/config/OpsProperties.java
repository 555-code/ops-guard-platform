package com.opsguard.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 平台核心配置属性绑定（对应 application.yml 中 ops.*）
 */
@Data
@Component
@ConfigurationProperties(prefix = "ops")
public class OpsProperties {

    private Storage storage = new Storage();
    private Security security = new Security();
    private Vision vision = new Vision();
    private Plagiarism plagiarism = new Plagiarism();
    private Llm llm = new Llm();

    @Data
    public static class Storage {
        private String uploadDir = "./uploads";
    }

    @Data
    public static class Security {
        private String jwtSecret;
        private long jwtExpireHours = 24;
        private boolean initDemoPasswords = true;
        private String demoPassword;
    }

    @Data
    public static class Vision {
        private String baseUrl = "http://127.0.0.1:8001";
        private int connectTimeoutMs = 2000;
        private int readTimeoutMs = 5000;
        private double lowConfidenceThreshold = 0.60;
    }

    @Data
    public static class Plagiarism {
        private int alertHammingThreshold = 12;
        private int topK = 5;
    }

    @Data
    public static class Llm {
        private String baseUrl = "https://api.deepseek.com/v1";
        private String apiKey = "";
        private String chatModel = "deepseek-chat";
        private String embeddingBaseUrl = "";
        private String embeddingApiKey = "";
        private String embeddingModel = "BAAI/bge-m3";
        private int timeoutSeconds = 60;
    }
}
