package com.example.autocase.ai;

import lombok.Builder;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
public class AiAnalysisResult {
    private String title;
    private String requirementSummary;
    private String observations;
    private String assumptions;
    @Builder.Default
    private List<AiScenario> scenarios = new ArrayList<>();
    @Builder.Default
    private List<AiArtifact> artifacts = new ArrayList<>();
    private String mode; // LIVE or STUB

    @Data
    @Builder
    public static class AiScenario {
        private String code;
        private String title;
        private String scenarioType;
        private String description;
        private String bddGherkin;
    }

    @Data
    @Builder
    public static class AiArtifact {
        private String filePath;
        private String fileType;
        private String language;
        private String content;
    }
}
