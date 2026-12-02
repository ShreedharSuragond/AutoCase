package com.example.autocase.integration;

import com.example.autocase.project.Project;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Reads commits/diffs from application repo A (live GitLab/GitHub or offline sample).
 * Output feeds generation requirements — tests are still written to repo B.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SourceCommitAnalyzer {

    private final GitLabClient gitLabClient;
    private final GitHubClient gitHubClient;

    public Map<String, Object> fetchLatestCommit(Project project) {
        String sourceId = resolveSourceProjectId(project);
        try {
            if ("GITHUB".equals(project.resolveGitProvider()) && gitHubClient.isLive() && sourceId != null) {
                return gitHubClient.fetchLatestCommit(sourceId, project.resolveSourceBranch());
            }
            if (gitLabClient.isLive() && sourceId != null) {
                return gitLabClient.fetchLatestCommit(sourceId, project.resolveSourceBranch());
            }
        } catch (Exception ex) {
            log.warn("Live latest commit failed, using offline sample: {}", ex.getMessage());
        }
        return demoLatestCommit(project);
    }

    public Map<String, Object> fetchCommitDiff(Project project, String sha) {
        String sourceId = resolveSourceProjectId(project);
        try {
            if ("GITHUB".equals(project.resolveGitProvider()) && gitHubClient.isLive()
                    && sourceId != null && sha != null && !sha.isBlank()) {
                return gitHubClient.fetchCommitDiff(sourceId, sha);
            }
            if (gitLabClient.isLive() && sourceId != null && sha != null && !sha.isBlank()) {
                return gitLabClient.fetchCommitDiff(sourceId, sha);
            }
        } catch (Exception ex) {
            log.warn("Live commit diff failed, using offline sample: {}", ex.getMessage());
        }
        return demoCommitDiff(project, sha);
    }

    public CommitAnalysis analyzeForGeneration(Project project, String shaOrNull) {
        Map<String, Object> commit = (shaOrNull == null || shaOrNull.isBlank())
                ? fetchLatestCommit(project)
                : fetchCommitDiff(project, shaOrNull);

        String sha = stringVal(commit.get("sha"), "a1b2c3d4e5f6789012345678abcdef0123456789");
        String message = stringVal(commit.get("message"), "feat(wizard): dual-repo intake and source-commit analysis");
        String author = stringVal(commit.get("author"), "dev@autocase.ai");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> files = commit.get("files") instanceof List<?> list
                ? (List<Map<String, Object>>) list
                : List.of();

        List<String> paths = files.stream()
                .map(f -> stringVal(f.get("path"), ""))
                .filter(p -> !p.isBlank())
                .filter(this::isRelevantPath)
                .limit(40)
                .toList();

        StringBuilder requirement = new StringBuilder();
        requirement.append("Source application commit analysis (repo A → generate tests into automation repo B).\n");
        requirement.append("Source repo: ").append(project.resolveSourceRepoUrl()).append("\n");
        requirement.append("Automation repo (delivery target): ").append(project.resolveAutomationRepoUrl()).append("\n");
        requirement.append("Commit: ").append(sha).append("\n");
        requirement.append("Author: ").append(author).append("\n");
        requirement.append("Message: ").append(message).append("\n\n");
        requirement.append("Changed files (filtered):\n");
        for (String path : paths) {
            requirement.append("- ").append(path).append("\n");
        }
        if (paths.isEmpty()) {
            requirement.append("- (no filtered paths; using commit message intent)\n");
        }
        requirement.append("\nDerive acceptance scenarios for the user-facing behavior implied by this change. ");
        requirement.append("Prefer reusing page-object / step patterns from the automation repository.\n");

        String observations = files.stream()
                .map(f -> stringVal(f.get("path"), "") + " [" + stringVal(f.get("status"), "modified") + "]")
                .filter(s -> !s.startsWith(" "))
                .limit(20)
                .collect(Collectors.joining("; "));

        return CommitAnalysis.builder()
                .sha(sha)
                .message(message)
                .author(author)
                .changedPaths(paths)
                .requirementText(requirement.toString())
                .observations(observations)
                .sourceRepoUrl(project.resolveSourceRepoUrl())
                .automationRepoUrl(project.resolveAutomationRepoUrl())
                .demo(!Boolean.TRUE.equals(commit.get("live")))
                .raw(commit)
                .build();
    }

    private boolean isRelevantPath(String path) {
        String p = path.toLowerCase(Locale.ROOT);
        if (p.endsWith(".md") || p.endsWith(".lock") || p.contains("package-lock") || p.contains("/docs/")) {
            return false;
        }
        return p.contains("/src/")
                || p.contains("/app/")
                || p.contains("/pages/")
                || p.contains("/components/")
                || p.contains("/controllers/")
                || p.contains("/api/")
                || p.endsWith(".java")
                || p.endsWith(".tsx")
                || p.endsWith(".ts")
                || p.endsWith(".jsx")
                || p.endsWith(".py")
                || p.endsWith(".vue");
    }

    private String resolveSourceProjectId(Project project) {
        if (project.getSourceGitlabProjectId() != null && !project.getSourceGitlabProjectId().isBlank()) {
            return project.getSourceGitlabProjectId().trim();
        }
        if ("GITHUB".equals(project.resolveGitProvider())) {
            return gitHubClient.inferOwnerRepoFromUrl(project.resolveSourceRepoUrl());
        }
        return gitLabClient.inferProjectPathFromUrl(project.resolveSourceRepoUrl());
    }

    private Map<String, Object> demoLatestCommit(Project project) {
        Map<String, Object> m = demoCommitDiff(project, "a1b2c3d4e5f6789012345678abcdef0123456789");
        m.put("source", "SAMPLE_COMMIT");
        m.put("live", false);
        return m;
    }

    private Map<String, Object> demoCommitDiff(Project project, String sha) {
        String id = sha == null || sha.isBlank() ? "c4f81a90b2e34d7a9f0156e8d3c2b1a098765432" : sha;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sha", id);
        out.put("shortSha", id.substring(0, Math.min(8, id.length())));
        out.put("message", "feat(wizard): dual-repo intake and source-commit analysis");
        out.put("author", "dev@autocase.ai");
        out.put("branch", project.resolveSourceBranch());
        out.put("sourceRepo", project.resolveSourceRepoUrl());
        out.put("live", false);
        out.put("source", "SAMPLE_COMMIT");
        out.put("files", List.of(
                Map.of("path", "backend/src/main/java/com/example/autocase/project/Project.java",
                        "status", "modified", "additions", 36, "deletions", 4),
                Map.of("path", "backend/src/main/java/com/example/autocase/integration/SourceCommitAnalyzer.java",
                        "status", "added", "additions", 180, "deletions", 0),
                Map.of("path", "frontend/src/components/AutomationWizardModal.tsx",
                        "status", "modified", "additions", 95, "deletions", 20),
                Map.of("path", "README.md", "status", "modified", "additions", 8, "deletions", 2)
        ));
        return out;
    }

    private static String stringVal(Object o, String fallback) {
        return o == null || String.valueOf(o).isBlank() ? fallback : String.valueOf(o);
    }

    @Data
    @Builder
    public static class CommitAnalysis {
        private String sha;
        private String message;
        private String author;
        private List<String> changedPaths;
        private String requirementText;
        private String observations;
        private String sourceRepoUrl;
        private String automationRepoUrl;
        private boolean demo;
        private Map<String, Object> raw;
    }
}
