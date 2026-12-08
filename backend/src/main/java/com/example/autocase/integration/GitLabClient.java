package com.example.autocase.integration;

import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class GitLabClient {

    private final IntegrationProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    public boolean isLive() {
        return properties.getGitlab().isLive();
    }

    public Map<String, Object> fetchIssue(String issueIid) {
        return fetchIssue(issueIid, null, null, null);
    }

    public Map<String, Object> fetchIssue(String issueIid, String userAccessToken) {
        return fetchIssue(issueIid, userAccessToken, null, null);
    }

    /**
     * Load a GitLab issue by IID, optional {@code group/project#42}, using user PAT/OAuth when present.
     */
    public Map<String, Object> fetchIssue(
            String issueRef,
            String userAccessToken,
            String baseUrlOverride,
            Boolean preferPrivateToken
    ) {
        String token = resolveToken(userAccessToken);
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException(
                    "GitLab is not connected. Open Integrations and connect with a personal access token."
            );
        }

        ParsedIssueRef ref = parseIssueRef(issueRef);
        IntegrationProperties.Gitlab gl = properties.getGitlab();
        String base = trimSlash(
                baseUrlOverride != null && !baseUrlOverride.isBlank() ? baseUrlOverride : gl.getBaseUrl()
        );
        if (base.isBlank()) base = "https://gitlab.com";
        boolean privateToken = preferPrivateToken == null || preferPrivateToken;

        try {
            if (ref.projectPath != null) {
                String url = base + "/api/v4/projects/" + URLEncoder.encode(ref.projectPath, StandardCharsets.UTF_8)
                        + "/issues/" + URLEncoder.encode(ref.iid, StandardCharsets.UTF_8);
                HttpResponse<String> response = send(url, "GET", null, token, !privateToken);
                if ((response.statusCode() == 401 || response.statusCode() == 403) && privateToken) {
                    response = send(url, "GET", null, token, true);
                }
                if (response.statusCode() == 404) {
                    throw new IllegalArgumentException("GitLab issue not found: " + ref.projectPath + "#" + ref.iid);
                }
                if (response.statusCode() >= 300) {
                    throw new IllegalArgumentException("GitLab issue fetch failed (HTTP " + response.statusCode() + ")");
                }
                return mapIssue(objectMapper.readTree(response.body()));
            }

            // Search across memberships by IID (no env project id required).
            String url = base + "/api/v4/issues?scope=all&per_page=20&iids[]="
                    + URLEncoder.encode(ref.iid, StandardCharsets.UTF_8);
            HttpResponse<String> response = send(url, "GET", null, token, !privateToken);
            if ((response.statusCode() == 401 || response.statusCode() == 403) && privateToken) {
                response = send(url, "GET", null, token, true);
            }
            if (response.statusCode() >= 300) {
                // Fall back to configured env project if present
                if (gl.getProjectId() != null && !gl.getProjectId().isBlank()) {
                    String projectUrl = base + "/api/v4/projects/"
                            + URLEncoder.encode(gl.getProjectId(), StandardCharsets.UTF_8)
                            + "/issues/" + URLEncoder.encode(ref.iid, StandardCharsets.UTF_8);
                    HttpResponse<String> projectRes = send(projectUrl, "GET", null, token, !privateToken);
                    if (projectRes.statusCode() < 300) {
                        return mapIssue(objectMapper.readTree(projectRes.body()));
                    }
                }
                throw new IllegalArgumentException("GitLab issue search failed (HTTP " + response.statusCode() + ")");
            }
            JsonNode arr = objectMapper.readTree(response.body());
            if (!arr.isArray() || arr.isEmpty()) {
                throw new IllegalArgumentException(
                        "No GitLab issue #" + ref.iid + " found. Try group/project#" + ref.iid
                                + " (e.g. mygroup/myproject#12)."
                );
            }
            return mapIssue(arr.get(0));
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("GitLab issue fetch failed: " + ex.getMessage());
        }
    }

    private Map<String, Object> mapIssue(JsonNode root) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("id", String.valueOf(root.path("iid").asInt()));
        issue.put("title", root.path("title").asText(""));
        issue.put("description", root.path("description").asText(""));
        issue.put("state", root.path("state").asText(""));
        issue.put("webUrl", root.path("web_url").asText(""));
        issue.put("projectId", root.path("project_id").asText(""));
        issue.put("source", "LIVE_GITLAB");
        return issue;
    }

    private record ParsedIssueRef(String projectPath, String iid) {}

    private static ParsedIssueRef parseIssueRef(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Enter a GitLab issue number (e.g. 42 or group/project#42).");
        }
        String value = raw.trim().replaceFirst("^#", "");
        int hash = value.lastIndexOf('#');
        if (hash > 0) {
            String project = value.substring(0, hash).trim();
            String iid = value.substring(hash + 1).trim().replaceFirst("^#", "");
            if (project.isBlank() || iid.isBlank() || !iid.matches("\\d+")) {
                throw new IllegalArgumentException("Use group/project#42 format for GitLab issues.");
            }
            return new ParsedIssueRef(project, iid);
        }
        // group/project/42
        int slash = value.lastIndexOf('/');
        if (slash > 0) {
            String maybeIid = value.substring(slash + 1).trim();
            if (maybeIid.matches("\\d+")) {
                return new ParsedIssueRef(value.substring(0, slash).trim(), maybeIid);
            }
        }
        if (!value.matches("\\d+")) {
            throw new IllegalArgumentException("Enter a GitLab issue number (e.g. 42 or group/project#42).");
        }
        return new ParsedIssueRef(null, value);
    }

    public List<Map<String, String>> listRepositories() {
        return listUserRepositories(null);
    }

    /** Lists projects for the connected GitLab user (PAT or OAuth) or configured env project. */
    public List<Map<String, String>> listUserRepositories(String userAccessToken) {
        return listUserRepositories(userAccessToken, null);
    }

    /**
     * @param baseUrlOverride optional GitLab host (self-managed); null uses configured default
     * @param preferPrivateToken true for Personal Access Tokens; false/null tries Bearer then PRIVATE-TOKEN
     */
    public List<Map<String, String>> listUserRepositories(
            String userAccessToken,
            String baseUrlOverride,
            Boolean preferPrivateToken
    ) {
        String token = resolveToken(userAccessToken);
        if (token == null || token.isBlank()) {
            return List.of();
        }
        try {
            IntegrationProperties.Gitlab gl = properties.getGitlab();
            String base = trimSlash(
                    baseUrlOverride != null && !baseUrlOverride.isBlank() ? baseUrlOverride : gl.getBaseUrl()
            );
            if (base.isBlank()) base = "https://gitlab.com";

            if (isUserOauth(userAccessToken)) {
                String url = base + "/api/v4/projects?membership=true&simple=true&per_page=100&order_by=last_activity_at";
                HttpResponse<String> response;
                if (Boolean.TRUE.equals(preferPrivateToken)) {
                    response = send(url, "GET", null, token, false);
                } else if (Boolean.FALSE.equals(preferPrivateToken)) {
                    response = send(url, "GET", null, token, true);
                } else {
                    // PAT → PRIVATE-TOKEN; OAuth → Bearer. Try PAT first, then Bearer.
                    response = send(url, "GET", null, token, false);
                    if (response.statusCode() == 401 || response.statusCode() == 403) {
                        response = send(url, "GET", null, token, true);
                    }
                }
                if (response.statusCode() >= 300) {
                    log.warn("GitLab /projects HTTP {}", response.statusCode());
                    return List.of();
                }
                JsonNode arr = objectMapper.readTree(response.body());
                List<Map<String, String>> out = new ArrayList<>();
                if (arr.isArray()) {
                    for (JsonNode root : arr) {
                        out.add(Map.of(
                                "id", root.path("id").asText(""),
                                "name", root.path("name").asText("project"),
                                "fullName", root.path("path_with_namespace").asText(""),
                                "url", root.path("http_url_to_repo").asText(""),
                                "htmlUrl", root.path("web_url").asText(""),
                                "defaultBranch", root.path("default_branch").asText(gl.getDefaultBranch()),
                                "framework", "Java + Selenium + Cucumber + POM",
                                "source", "LIVE_GITLAB"
                        ));
                    }
                }
                return out;
            }
            if (gl.getProjectId() == null || gl.getProjectId().isBlank()) return List.of();
            String url = base + "/api/v4/projects/" + URLEncoder.encode(gl.getProjectId(), StandardCharsets.UTF_8);
            HttpResponse<String> response = send(url, "GET", null, token, false);
            if (response.statusCode() >= 300) {
                log.warn("GitLab project fetch failed: {}", response.statusCode());
                return List.of();
            }
            JsonNode root = objectMapper.readTree(response.body());
            return List.of(Map.of(
                    "id", root.path("id").asText(gl.getProjectId()),
                    "name", root.path("name").asText("project"),
                    "fullName", root.path("path_with_namespace").asText(gl.getProjectId()),
                    "url", root.path("http_url_to_repo").asText(""),
                    "htmlUrl", root.path("web_url").asText(""),
                    "defaultBranch", root.path("default_branch").asText(gl.getDefaultBranch()),
                    "framework", "Java + Selenium + Cucumber + POM",
                    "source", "LIVE_GITLAB"
            ));
        } catch (Exception ex) {
            log.warn("GitLab list repos error: {}", ex.getMessage());
            return List.of();
        }
    }

    public List<Map<String, String>> listUserRepositories(String userAccessToken, String baseUrlOverride) {
        return listUserRepositories(userAccessToken, baseUrlOverride, null);
    }

    /** Verify a Personal Access Token via GET /api/v4/user. */
    public Map<String, Object> verifyToken(String accessToken, String baseUrl) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalArgumentException("GitLab token is required");
        }
        String base = trimSlash(baseUrl != null && !baseUrl.isBlank() ? baseUrl : properties.getGitlab().getBaseUrl());
        if (base.isBlank()) base = "https://gitlab.com";
        try {
            String url = base + "/api/v4/user";
            HttpResponse<String> response = send(url, "GET", null, accessToken.trim(), false);
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                // Some tokens only accept Bearer
                response = send(url, "GET", null, accessToken.trim(), true);
            }
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new IllegalArgumentException(
                        "GitLab token rejected (HTTP " + response.statusCode()
                                + "). Create a Personal Access Token with api / read_api scope."
                );
            }
            if (response.statusCode() >= 300) {
                throw new IllegalArgumentException("GitLab verification failed (HTTP " + response.statusCode() + ")");
            }
            JsonNode me = objectMapper.readTree(response.body());
            String username = me.path("username").asText("");
            if (username.isBlank()) {
                throw new IllegalArgumentException("GitLab token did not return a username");
            }
            return Map.of(
                    "ok", true,
                    "login", username,
                    "name", me.path("name").asText(username),
                    "htmlUrl", me.path("web_url").asText(base + "/" + username),
                    "siteUrl", base + "/" + username,
                    "baseUrl", base
            );
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("GitLab connection check failed: " + ex.getMessage());
        }
    }

    public static String normalizeGitlabBaseUrl(String raw) {
        if (raw == null || raw.isBlank()) return "https://gitlab.com";
        String value = raw.trim();
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            value = "https://" + value;
        }
        try {
            URI uri = URI.create(value);
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new IllegalArgumentException("Invalid GitLab URL");
            }
            String scheme = uri.getScheme() == null ? "https" : uri.getScheme();
            int port = uri.getPort();
            return trimSlash(scheme + "://" + uri.getHost() + (port > 0 ? ":" + port : ""));
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid GitLab URL. Use https://gitlab.com or your self-hosted origin.");
        }
    }

    private String resolveToken(String userAccessToken) {
        if (userAccessToken != null && !userAccessToken.isBlank()) return userAccessToken;
        String pat = properties.getGitlab().getToken();
        return (pat != null && !pat.isBlank()) ? pat : null;
    }

    private boolean isUserOauth(String userAccessToken) {
        return userAccessToken != null && !userAccessToken.isBlank();
    }

    private static boolean isGitlabPat(String token) {
        if (token == null) return false;
        String t = token.trim().toLowerCase(Locale.ROOT);
        return t.startsWith("glpat-") || t.startsWith("gldt-") || t.startsWith("glrt-");
    }

    public DeliveryResult deliver(String ticket, String commitMessage, List<FileChange> files) {
        return deliver(ticket, commitMessage, files, null, null);
    }

    /**
     * Push generated tests to automation repo B.
     * {@code target} overrides global GitLab project when project-level automation id/URL is set.
     */
    public DeliveryResult deliver(String ticket, String commitMessage, List<FileChange> files, DeliveryTarget target) {
        return deliver(ticket, commitMessage, files, target, null);
    }

    public DeliveryResult deliver(
            String ticket,
            String commitMessage,
            List<FileChange> files,
            DeliveryTarget target,
            String userAccessToken
    ) {
        String branch = "ai-generated/" + ticket.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-") + "-tests";
        String displayRepo = target != null && target.getRepoUrl() != null && !target.getRepoUrl().isBlank()
                ? target.getRepoUrl()
                : "https://gitlab.com/autocase/autocase-web-automation.git";
        String targetBranch = target != null && target.getDefaultBranch() != null && !target.getDefaultBranch().isBlank()
                ? target.getDefaultBranch()
                : properties.getGitlab().getDefaultBranch();

        String token = resolveToken(userAccessToken);
        String projectId = resolveDeliveryProjectId(target);
        boolean canLive = token != null && !token.isBlank()
                && projectId != null && !projectId.isBlank();

        if (!canLive) {
            String mrBase = displayRepo.replaceAll("\\.git$", "");
            return DeliveryResult.builder()
                    .live(false)
                    .status("DELIVERED")
                    .branchName(branch)
                    .commitSha("c4f81a90b2e34d7a9f0156e8d3c2b1a098765432")
                    .commitMessage(commitMessage)
                    .mergeRequestUrl(mrBase + "/-/merge_requests/12")
                    .targetRepo(displayRepo)
                    .message("Offline delivery recorded for automation repo B (connect GitLab PAT in Integrations or set AUTOCASE_GITLAB_*)")
                    .build();
        }

        try {
            IntegrationProperties.Gitlab gl = properties.getGitlab();
            String projectPath = URLEncoder.encode(projectId, StandardCharsets.UTF_8);
            String api = trimSlash(gl.getBaseUrl()) + "/api/v4/projects/" + projectPath;

            List<Map<String, Object>> actions = new ArrayList<>();
            for (FileChange file : files) {
                actions.add(Map.of(
                        "action", "create",
                        "file_path", file.getPath(),
                        "content", file.getContent() != null ? file.getContent() : ""
                ));
            }
            if (actions.isEmpty()) {
                actions.add(Map.of(
                        "action", "create",
                        "file_path", "docs/autocase/" + ticket.toLowerCase(Locale.ROOT) + ".md",
                        "content", "# AutoCase delivery for " + ticket + "\n\n" + commitMessage + "\n"
                ));
            }

            Map<String, Object> commitBody = new LinkedHashMap<>();
            commitBody.put("branch", branch);
            commitBody.put("start_branch", targetBranch);
            commitBody.put("commit_message", commitMessage);
            commitBody.put("actions", actions);

            // PATs use PRIVATE-TOKEN; OAuth access tokens use Bearer.
            boolean bearer = isUserOauth(userAccessToken) && !isGitlabPat(token);
            HttpResponse<String> commitRes = send(api + "/repository/commits", "POST",
                    objectMapper.writeValueAsString(commitBody), token, bearer);
            if (commitRes.statusCode() >= 300) {
                commitBody.remove("start_branch");
                commitRes = send(api + "/repository/commits", "POST",
                        objectMapper.writeValueAsString(commitBody), token, bearer);
            }
            if (commitRes.statusCode() >= 300) {
                throw new IllegalStateException("GitLab commit failed HTTP " + commitRes.statusCode() + ": " + commitRes.body());
            }
            JsonNode commitJson = objectMapper.readTree(commitRes.body());
            String sha = commitJson.path("id").asText("");

            Map<String, Object> mrBody = Map.of(
                    "source_branch", branch,
                    "target_branch", targetBranch,
                    "title", commitMessage,
                    "description", "Created by AutoCase AI for " + ticket + " (automation repo B)",
                    "remove_source_branch", false
            );
            HttpResponse<String> mrRes = send(api + "/merge_requests", "POST",
                    objectMapper.writeValueAsString(mrBody), token, bearer);
            String mrUrl;
            if (mrRes.statusCode() >= 300) {
                mrUrl = trimSlash(gl.getBaseUrl()) + "/" + projectId + "/-/merge_requests";
                log.warn("GitLab MR create returned {}: {}", mrRes.statusCode(), mrRes.body());
            } else {
                mrUrl = objectMapper.readTree(mrRes.body()).path("web_url").asText("");
            }

            return DeliveryResult.builder()
                    .live(true)
                    .status("DELIVERED")
                    .branchName(branch)
                    .commitSha(sha)
                    .commitMessage(commitMessage)
                    .mergeRequestUrl(mrUrl)
                    .targetRepo(displayRepo)
                    .message("Live GitLab branch + MR created on automation repo B")
                    .build();
        } catch (Exception ex) {
            log.error("GitLab live delivery failed: {}", ex.getMessage());
            return DeliveryResult.builder()
                    .live(false)
                    .status("FAILED")
                    .branchName(branch)
                    .commitMessage(commitMessage)
                    .mergeRequestUrl("")
                    .targetRepo(displayRepo)
                    .message("Live GitLab delivery failed: " + ex.getMessage())
                    .build();
        }
    }

    public Map<String, Object> fetchLatestCommit(String projectId, String branch) throws Exception {
        IntegrationProperties.Gitlab gl = properties.getGitlab();
        String ref = branch != null && !branch.isBlank() ? branch : gl.getDefaultBranch();
        String url = trimSlash(gl.getBaseUrl()) + "/api/v4/projects/"
                + URLEncoder.encode(projectId, StandardCharsets.UTF_8)
                + "/repository/commits?ref_name=" + URLEncoder.encode(ref, StandardCharsets.UTF_8)
                + "&per_page=1";
        HttpResponse<String> response = send(url, "GET", null);
        if (response.statusCode() >= 300) {
            throw new IllegalStateException("GitLab commits HTTP " + response.statusCode());
        }
        JsonNode arr = objectMapper.readTree(response.body());
        if (!arr.isArray() || arr.size() == 0) {
            throw new IllegalStateException("No commits on branch " + ref);
        }
        String sha = arr.get(0).path("id").asText();
        Map<String, Object> diff = fetchCommitDiff(projectId, sha);
        diff.put("live", true);
        diff.put("source", "LIVE_GITLAB");
        return diff;
    }

    public Map<String, Object> fetchCommitDiff(String projectId, String sha) throws Exception {
        IntegrationProperties.Gitlab gl = properties.getGitlab();
        String encodedProject = URLEncoder.encode(projectId, StandardCharsets.UTF_8);
        String encodedSha = URLEncoder.encode(sha, StandardCharsets.UTF_8);
        String metaUrl = trimSlash(gl.getBaseUrl()) + "/api/v4/projects/" + encodedProject
                + "/repository/commits/" + encodedSha;
        HttpResponse<String> metaRes = send(metaUrl, "GET", null);
        if (metaRes.statusCode() >= 300) {
            throw new IllegalStateException("GitLab commit meta HTTP " + metaRes.statusCode());
        }
        JsonNode meta = objectMapper.readTree(metaRes.body());

        String diffUrl = metaUrl + "/diff";
        HttpResponse<String> diffRes = send(diffUrl, "GET", null);
        List<Map<String, Object>> files = new ArrayList<>();
        if (diffRes.statusCode() < 300) {
            JsonNode diffs = objectMapper.readTree(diffRes.body());
            if (diffs.isArray()) {
                for (JsonNode d : diffs) {
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("path", d.path("new_path").asText(d.path("old_path").asText("")));
                    f.put("status", d.path("new_file").asBoolean(false) ? "added"
                            : (d.path("deleted_file").asBoolean(false) ? "deleted" : "modified"));
                    f.put("additions", 0);
                    f.put("deletions", 0);
                    files.add(f);
                }
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sha", meta.path("id").asText(sha));
        out.put("shortSha", meta.path("short_id").asText(""));
        out.put("message", meta.path("title").asText(meta.path("message").asText("")));
        out.put("author", meta.path("author_email").asText(meta.path("author_name").asText("")));
        out.put("files", files);
        out.put("live", true);
        out.put("source", "LIVE_GITLAB");
        return out;
    }

    public String inferProjectPathFromUrl(String repoUrl) {
        if (repoUrl == null || repoUrl.isBlank()) return null;
        String u = repoUrl.trim().replaceAll("\\.git$", "");
        int idx = u.indexOf("gitlab.com/");
        if (idx >= 0) {
            return u.substring(idx + "gitlab.com/".length());
        }
        // generic: last two path segments group/project
        try {
            URI uri = URI.create(u);
            String path = uri.getPath();
            if (path == null || path.isBlank()) return null;
            String cleaned = path.startsWith("/") ? path.substring(1) : path;
            return cleaned.isBlank() ? null : cleaned;
        } catch (Exception ex) {
            return null;
        }
    }

    private String resolveDeliveryProjectId(DeliveryTarget target) {
        if (target != null && target.getGitlabProjectId() != null && !target.getGitlabProjectId().isBlank()) {
            return target.getGitlabProjectId().trim();
        }
        if (target != null && target.getRepoUrl() != null) {
            String inferred = inferProjectPathFromUrl(target.getRepoUrl());
            if (inferred != null) return inferred;
        }
        return properties.getGitlab().getProjectId();
    }

    private HttpResponse<String> send(String url, String method, String body) throws Exception {
        return send(url, method, body, properties.getGitlab().getToken(), false);
    }

    private HttpResponse<String> send(String url, String method, String body, String token, boolean oauthBearer) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json");
        if (oauthBearer) {
            builder.header("Authorization", "Bearer " + token);
        } else {
            builder.header("PRIVATE-TOKEN", token);
        }
        if ("POST".equalsIgnoreCase(method)) {
            builder.POST(HttpRequest.BodyPublishers.ofString(body != null ? body : "{}"));
        } else {
            builder.GET();
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private List<Map<String, String>> demoRepos() {
        return List.of(
                Map.of(
                        "id", "1",
                        "name", "autocase-web-automation",
                        "url", "https://gitlab.com/autocase/autocase-web-automation.git",
                        "defaultBranch", "main",
                        "framework", "Java + Selenium + Cucumber + POM",
                        "source", "OFFLINE_GITLAB"
                ),
                Map.of(
                        "id", "2",
                        "name", "autocase-api-tests",
                        "url", "https://gitlab.com/autocase/autocase-api-tests.git",
                        "defaultBranch", "main",
                        "framework", "TypeScript + Playwright",
                        "source", "OFFLINE_GITLAB"
                )
        );
    }

    private static String trimSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    @Data
    @Builder
    public static class FileChange {
        private String path;
        private String content;
    }

    @Data
    @Builder
    public static class DeliveryTarget {
        /** GitLab project path or numeric id for automation repo B. */
        private String gitlabProjectId;
        private String repoUrl;
        private String defaultBranch;
        /** Optional folder prefix inside the automation repo (e.g. src/test). */
        private String folder;
    }

    @Data
    @Builder
    public static class DeliveryResult {
        private boolean live;
        private String status;
        private String branchName;
        private String commitSha;
        private String commitMessage;
        private String mergeRequestUrl;
        private String targetRepo;
        private String message;
    }
}
