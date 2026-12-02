package com.example.autocase.project;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
public class ProjectDto {
    private UUID id;
    private String name;
    private String projectKey;
    private String description;
    /** Automation repo (B) — same as automationRepoUrl for clients. */
    private String defaultRepoUrl;
    private String defaultBranch;
    private String sourceRepoUrl;
    private String sourceBranch;
    private String automationRepoUrl;
    /** Folder in the test repo where generated files are written. */
    private String automationFolder;
    private String automationGitlabProjectId;
    private String sourceGitlabProjectId;
    private String gitProvider;
    private String framework;
    private String ownerEmail;
    private LocalDateTime createdAt;
}
