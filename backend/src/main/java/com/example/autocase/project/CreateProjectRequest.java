package com.example.autocase.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CreateProjectRequest {

    @NotBlank
    @Size(max = 120)
    private String name;

    @NotBlank
    @Size(min = 2, max = 20)
    private String projectKey;

    @Size(max = 500)
    private String description;

    /** Prefer automationRepoUrl; still accepted as automation target for older clients. */
    @Size(max = 255)
    private String defaultRepoUrl;

    @Size(max = 80)
    private String defaultBranch;

    @Size(max = 255)
    private String sourceRepoUrl;

    @Size(max = 80)
    private String sourceBranch;

    @Size(max = 255)
    private String automationRepoUrl;

    /** Folder in the test repo for generated files (e.g. src/test, tests/e2e). */
    @Size(max = 255)
    private String automationFolder;

    @Size(max = 200)
    private String automationGitlabProjectId;

    @Size(max = 200)
    private String sourceGitlabProjectId;

    /** GITLAB | GITHUB | AUTO */
    @Size(max = 20)
    private String gitProvider;

    @Size(max = 100)
    private String framework;
}
