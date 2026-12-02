package com.example.autocase.playwright;

import lombok.Builder;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
@Builder
public class PlaywrightGenerateResponse {
    private String flowName;
    private String targetUrl;
    private String mode;
    private UUID generationId;
    private String generationStatus;

    @Builder.Default
    private List<ScenarioOut> scenarios = new ArrayList<>();

    @Builder.Default
    private List<ArtifactOut> artifacts = new ArrayList<>();

    @Builder.Default
    private List<RecordedElementDto> elementsUsed = new ArrayList<>();

    @Data
    @Builder
    public static class ScenarioOut {
        private String code;
        private String title;
        private String scenarioType;
        private String description;
        private String bddGherkin;
    }

    @Data
    @Builder
    public static class ArtifactOut {
        private String filePath;
        private String fileType;
        private String language;
        private String content;
    }
}
