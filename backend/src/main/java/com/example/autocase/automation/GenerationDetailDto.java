package com.example.autocase.automation;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
public class GenerationDetailDto {
    private UUID id;
    private String status;
    private String title;
    private String jiraTicketId;
    private String instructionType;
    private String projectKey;
    private String projectName;
    private String targetRepo;
    private String targetBranch;
    private String targetFolder;
    private String sourceRepo;
    private String sourceCommitSha;
    private String sourceCommitMessage;
    private String triggerType;
    private String framework;
    private String requirementSummary;
    private String observations;
    private String assumptions;
    private Double detectionConfidence;
    private String language;
    private String buildTool;
    private String aiMode;
    private List<ScenarioDto> scenarios;
    private List<ArtifactDto> artifacts;
    private ValidationDto validation;
    private DeliveryDto delivery;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @Data
    @Builder
    public static class ScenarioDto {
        private UUID id;
        private String code;
        private String title;
        private String scenarioType;
        private String description;
        private String status;
        private int orderIndex;
    }

    @Data
    @Builder
    public static class ArtifactDto {
        private UUID id;
        private String filePath;
        private String fileType;
        private String language;
        private String content;
    }

    @Data
    @Builder
    public static class ValidationDto {
        private String status;
        private boolean structurePassed;
        private boolean syntaxPassed;
        private boolean locatorChecksPassed;
        private boolean stepBindingPassed;
        private String executionStatus;
        private String summary;
        private Long executionTimeMs;
    }

    @Data
    @Builder
    public static class DeliveryDto {
        private String status;
        private String branchName;
        private String commitSha;
        private String commitMessage;
        private String mergeRequestUrl;
    }
}
