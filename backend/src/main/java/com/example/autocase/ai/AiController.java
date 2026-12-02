package com.example.autocase.ai;

import com.example.autocase.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiGenerationService aiGenerationService;
    private final AiProperties properties;

    @GetMapping("/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> status() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "mode", aiGenerationService.modeLabel(),
                "live", aiGenerationService.isLive(),
                "provider", properties.getProvider(),
                "model", properties.getModel(),
                "message", aiGenerationService.isLive()
                        ? "Live AI enabled via configured API key"
                        : "Demo AI stub active. Set AUTOCASE_AI_API_KEY (and autocase.ai.provider=openai) for live generation."
        )));
    }
}
