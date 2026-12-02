package com.example.autocase.automation;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class CreateGenerationRequest {

    private UUID projectId;

    @Size(max = 20)
    private String projectKey;

    /** Optional when GitLab / manual sources are used. */
    @Size(max = 50)
    private String jiraTicketId;

    @Size(max = 50)
    private String gitlabIssueId;

    @Size(max = 200)
    private String title;

    @Size(max = 200)
    private String instructionType;

    /** Combined / manual requirement text. */
    private String manualRequirement;

    /** Selected instruction sources from UI (jira, gitlab, manual, screenshot, video, existing-tests, api-doc). */
    private List<String> sources = new ArrayList<>();

    /** Uploaded reference file names (screenshot/video/tests/openapi). */
    private List<String> attachments = new ArrayList<>();

    /** Optional pasted OpenAPI / API notes. */
    private String apiSpecText;

    /** Optional pasted existing test cases. */
    private String existingTestsText;

    /** Optional video observations / transcript notes. */
    private String videoNotes;

    /** Override framework/language if user wants; otherwise project default is used. */
    @Size(max = 120)
    private String frameworkOverride;

    /** When true, analyze latest (or given) commit on source repo A. */
    private Boolean analyzeSourceCommit;

    @Size(max = 80)
    private String sourceCommitSha;

    /** MANUAL | COMMIT_MANUAL | COMMIT_WEBHOOK */
    @Size(max = 40)
    private String triggerType;
}
