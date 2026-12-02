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
        return apiKey != null && !apiKey.isBlank()
                && ("openai".equalsIgnoreCase(provider) || "live".equalsIgnoreCase(provider));
    }
}
