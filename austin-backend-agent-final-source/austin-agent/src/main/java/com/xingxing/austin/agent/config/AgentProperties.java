package com.xingxing.austin.agent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "austin.agent")
public class AgentProperties {

    private boolean enabled = true;
    private final Security security = new Security();
    private final RateLimit rateLimit = new RateLimit();
    private final Llm llm = new Llm();

    @Data
    public static class Security {
        private boolean apiKeyEnabled = false;
        private String apiKey = "";
        private boolean operatorRequired = false;
    }

    @Data
    public static class RateLimit {
        private boolean enabled = true;
        private int requestsPerMinute = 30;
    }

    @Data
    public static class Llm {
        private boolean enabled = false;
        private String baseUrl = "https://api.openai.com/v1/chat/completions";
        private String apiKey = "";
        private String model = "gpt-4o-mini";
        private int connectTimeoutSeconds = 5;
        private int readTimeoutSeconds = 20;
    }
}
