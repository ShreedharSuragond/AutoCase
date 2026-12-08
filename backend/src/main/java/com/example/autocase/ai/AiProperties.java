package com.example.autocase.ai;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "autocase.ai")
public class AiProperties {
    /** stub | openai */
    private String provider = "stub";
    private String apiKey = "";
    private String baseUrl = "https://api.openai.com/v1";
    private String model = "gpt-4o-mini";
    private int timeoutSeconds = 60;

    public boolean isLiveConfigured() {
        String key = resolveApiKey();
        return key != null && !key.isBlank()
                && ("openai".equalsIgnoreCase(provider) || "live".equalsIgnoreCase(provider));
    }

    /** Prefer explicit autocase.ai.api-key; fall back to OPENAI_API_KEY if present. */
    public String resolveApiKey() {
        if (apiKey != null && !apiKey.isBlank()) {
            return apiKey.trim();
        }
        String env = System.getenv("OPENAI_API_KEY");
        return env != null ? env.trim() : "";
    }

    public String getApiKey() {
        return resolveApiKey();
    }
}
