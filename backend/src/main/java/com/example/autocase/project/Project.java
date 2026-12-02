package com.example.autocase.project;

import com.example.autocase.user.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "projects")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, unique = true, length = 20)
    private String projectKey;

    @Column(length = 500)
    private String description;

    /**
     * Legacy / alias for automation repo. Prefer {@link #automationRepoUrl}.
     * Kept so existing rows and APIs keep working.
     */
    @Column(length = 255)
    @Builder.Default
    private String defaultRepoUrl = "https://gitlab.com/autocase/autocase-web-automation.git";

    @Column(length = 80)
    @Builder.Default
    private String defaultBranch = "main";

    /** Application under test (repo A) — analyzed for features / commits. */
    @Column(length = 255)
    private String sourceRepoUrl;

    @Column(length = 80)
    @Builder.Default
    private String sourceBranch = "main";

    /** Where AutoCase writes tests / opens MRs (repo B). */
    @Column(length = 255)
    private String automationRepoUrl;

    /**
     * Folder inside the automation repo where generated files are written
     * (e.g. {@code src/test} or {@code tests/e2e}). Relative, no leading slash.
     */
    @Column(length = 255)
    @Builder.Default
    private String automationFolder = "src/test";

    /** Optional GitLab project path/id for automation delivery override. */
    @Column(length = 200)
    private String automationGitlabProjectId;

    /** Optional GitLab project path/id for source (A) commit/diff fetch. */
    @Column(length = 200)
    private String sourceGitlabProjectId;

    /**
     * GITLAB | GITHUB | AUTO (detect from automation/source URL).
     * Delivery and commit analysis follow this provider.
     */
    @Column(length = 20)
    @Builder.Default
    private String gitProvider = "AUTO";

    @Column(length = 100)
    @Builder.Default
    private String framework = "Java + Selenium + Cucumber + POM";

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id")
    private User owner;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    public String resolveAutomationRepoUrl() {
        if (automationRepoUrl != null && !automationRepoUrl.isBlank()) {
            return automationRepoUrl.trim();
        }
        return defaultRepoUrl;
    }

    public String resolveSourceRepoUrl() {
        return sourceRepoUrl != null && !sourceRepoUrl.isBlank() ? sourceRepoUrl.trim() : null;
    }

    public String resolveSourceBranch() {
        return sourceBranch != null && !sourceBranch.isBlank() ? sourceBranch.trim() : "main";
    }

    public String resolveAutomationBranch() {
        return defaultBranch != null && !defaultBranch.isBlank() ? defaultBranch.trim() : "main";
    }

    /** Normalized folder prefix for delivery (no leading/trailing slashes). */
    public String resolveAutomationFolder() {
        if (automationFolder == null || automationFolder.isBlank()) {
            return "src/test";
        }
        String folder = automationFolder.trim().replace('\\', '/');
        while (folder.startsWith("/")) folder = folder.substring(1);
        while (folder.endsWith("/")) folder = folder.substring(0, folder.length() - 1);
        return folder.isBlank() ? "src/test" : folder;
    }

    /** Resolved SCM for delivery / webhooks. */
    public String resolveGitProvider() {
        if (gitProvider != null && !gitProvider.isBlank() && !"AUTO".equalsIgnoreCase(gitProvider.trim())) {
            return gitProvider.trim().toUpperCase();
        }
        String auto = resolveAutomationRepoUrl();
        String source = resolveSourceRepoUrl();
        if (com.example.autocase.integration.GitHubClient.looksLikeGitHub(auto)
                || com.example.autocase.integration.GitHubClient.looksLikeGitHub(source)) {
            return "GITHUB";
        }
        return "GITLAB";
    }
}
