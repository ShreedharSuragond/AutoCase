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
import java.util.Base64;

@Slf4j
@Service
@RequiredArgsConstructor
public class GitHubClient {

    private final IntegrationProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    public boolean isLive() {
        return properties.getGithub().isLive();
    }

    public Map<String, Object> fetchIssue(String issueNumber) {
        return fetchIssue(issueNumber, null);
    }

    public Map<String, Object> fetchIssue(String issueNumber, String userAccessToken) {
        String token = resolveToken(userAccessToken);
        if (token == null || token.isBlank()) {
            return offlineIssue(issueNumber);
        }
        try {
            IntegrationProperties.Github gh = properties.getGithub();
            String repo = gh.getRepository();
            if (repo == null || repo.isBlank()) {
                Map<String, Object> fallback = offlineIssue(issueNumber);
                fallback.put("liveError", "Set AUTOCASE_GITHUB_REPOSITORY for issue fetch");
                return fallback;
            }
            String url = trimSlash(gh.getApiUrl()) + "/repos/" + repo + "/issues/"
                    + URLEncoder.encode(issueNumber.replace("#", ""), StandardCharsets.UTF_8);
            HttpResponse<String> response = sendWithToken(url, "GET", null, token);
            if (response.statusCode() >= 300) {
                Map<String, Object> fallback = offlineIssue(issueNumber);
                fallback.put("source", "OFFLINE_GITHUB_FALLBACK");
                fallback.put("liveError", "GitHub HTTP " + response.statusCode());
                return fallback;
            }
            JsonNode root = objectMapper.readTree(response.body());
            Map<String, Object> issue = new LinkedHashMap<>();
            issue.put("id", String.valueOf(root.path("number").asInt()));
            issue.put("title", root.path("title").asText(""));
            issue.put("description", root.path("body").asText(""));
            issue.put("state", root.path("state").asText(""));
            issue.put("webUrl", root.path("html_url").asText(""));
            issue.put("source", "LIVE_GITHUB");
            return issue;
        } catch (Exception ex) {
            log.warn("GitHub issue fetch failed: {}", ex.getMessage());
            Map<String, Object> fallback = offlineIssue(issueNumber);
            fallback.put("source", "OFFLINE_GITHUB_FALLBACK");
            fallback.put("liveError", ex.getMessage());
            return fallback;
        }
    }

    public List<Map<String, String>> listRepositories() {
        return listUserRepositories(null);
    }

    /** Lists repos for the authenticated GitHub user (OAuth token preferred, else env PAT). */
    public List<Map<String, String>> listUserRepositories(String userAccessToken) {
        String token = resolveToken(userAccessToken);
        if (token == null || token.isBlank()) {
            return List.of();
        }
        try {
            String url = trimSlash(properties.getGithub().getApiUrl())
                    + "/user/repos?per_page=100&sort=updated&affiliation=owner,collaborator,organization_member";
            HttpResponse<String> response = sendWithToken(url, "GET", null, token);
            if (response.statusCode() >= 300) {
                log.warn("GitHub /user/repos HTTP {}", response.statusCode());
                return offlineRepos();
            }
            JsonNode arr = objectMapper.readTree(response.body());
            List<Map<String, String>> out = new ArrayList<>();
            if (arr.isArray()) {
                for (JsonNode root : arr) {
                    out.add(Map.of(
                            "id", root.path("id").asText(""),
                            "name", root.path("name").asText("repo"),
                            "fullName", root.path("full_name").asText(""),
                            "url", root.path("clone_url").asText(""),
                            "htmlUrl", root.path("html_url").asText(""),
                            "defaultBranch", root.path("default_branch").asText("main"),
                            "private", String.valueOf(root.path("private").asBoolean(false)),
                            "description", root.path("description").asText(""),
                            "source", "LIVE_GITHUB"
                    ));
                }
            }
            return out;
        } catch (Exception ex) {
            log.warn("GitHub list user repos error: {}", ex.getMessage());
            return List.of();
        }
    }

    /**
     * List branches for owner/repo (e.g. {@code octocat/Hello-World}).
     */
    public List<Map<String, String>> listBranches(String fullName, String userAccessToken) {
        String token = resolveToken(userAccessToken);
        if (fullName == null || fullName.isBlank()) return List.of();
        String ownerRepo = fullName.trim();
        if (token == null || token.isBlank()) {
            return List.of(
                    Map.of("name", "main", "default", "true"),
                    Map.of("name", "develop", "default", "false")
            );
        }
        try {
            String url = trimSlash(properties.getGithub().getApiUrl())
                    + "/repos/" + ownerRepo + "/branches?per_page=100";
            HttpResponse<String> response = sendWithToken(url, "GET", null, token);
            if (response.statusCode() >= 300) {
                log.warn("GitHub branches HTTP {} for {}", response.statusCode(), ownerRepo);
                return List.of(Map.of("name", "main", "default", "true"));
            }
            JsonNode arr = objectMapper.readTree(response.body());
            List<Map<String, String>> out = new ArrayList<>();
            if (arr.isArray()) {
                for (JsonNode root : arr) {
                    out.add(Map.of(
                            "name", root.path("name").asText(""),
                            "protected", String.valueOf(root.path("protected").asBoolean(false)),
                            "default", "false"
                    ));
                }
            }
            return out;
        } catch (Exception ex) {
            log.warn("GitHub list branches error: {}", ex.getMessage());
            return List.of(Map.of("name", "main", "default", "true"));
        }
    }

    /** Verify a user PAT / OAuth token via GET /user. */
    public Map<String, Object> verifyToken(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalArgumentException("GitHub token is required");
        }
        try {
            String url = trimSlash(properties.getGithub().getApiUrl()) + "/user";
            HttpResponse<String> response = sendWithToken(url, "GET", null, accessToken.trim());
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new IllegalArgumentException(
                        "GitHub token rejected (HTTP " + response.statusCode()
                                + "). Create a Personal Access Token with repo scope and try again."
                );
            }
            if (response.statusCode() >= 300) {
                throw new IllegalArgumentException("GitHub verification failed (HTTP " + response.statusCode() + ")");
            }
            JsonNode me = objectMapper.readTree(response.body());
            String login = me.path("login").asText("");
            if (login.isBlank()) {
                throw new IllegalArgumentException("GitHub token did not return a user login");
            }
            return Map.of(
                    "ok", true,
                    "login", login,
                    "name", me.path("name").asText(login),
                    "htmlUrl", me.path("html_url").asText("https://github.com/" + login),
                    "siteUrl", "https://github.com/" + login
            );
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("GitHub connection check failed: " + ex.getMessage());
        }
    }

    private String resolveToken(String userAccessToken) {
        if (userAccessToken != null && !userAccessToken.isBlank()) return userAccessToken;
        String pat = properties.getGithub().getToken();
        return (pat != null && !pat.isBlank()) ? pat : null;
    }

    public GitLabClient.DeliveryResult deliver(
            String ticket,
            String commitMessage,
            List<GitLabClient.FileChange> files,
            GitLabClient.DeliveryTarget target
    ) {
        return deliver(ticket, commitMessage, files, target, null);
    }

    public GitLabClient.DeliveryResult deliver(
            String ticket,
            String commitMessage,
            List<GitLabClient.FileChange> files,
            GitLabClient.DeliveryTarget target,
            String userAccessToken
    ) {
        String branch = "ai-generated/" + ticket.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-") + "-tests";
        String displayRepo = target != null && target.getRepoUrl() != null && !target.getRepoUrl().isBlank()
                ? target.getRepoUrl()
                : "https://github.com/autocase/autocase-web-automation.git";
        String targetBranch = target != null && target.getDefaultBranch() != null && !target.getDefaultBranch().isBlank()
                ? target.getDefaultBranch()
                : properties.getGithub().getDefaultBranch();

        String token = resolveToken(userAccessToken);
        String ownerRepo = resolveOwnerRepo(target);
        boolean canLive = token != null && !token.isBlank()
                && ownerRepo != null && !ownerRepo.isBlank();

        if (!canLive) {
            String prBase = displayRepo.replaceAll("\\.git$", "");
            return GitLabClient.DeliveryResult.builder()
                    .live(false)
                    .status("DELIVERED")
                    .branchName(branch)
                    .commitSha("d1e2f3a4b5c678901234567890abcdef12345678")
                    .commitMessage(commitMessage)
                    .mergeRequestUrl(prBase + "/pull/8")
                    .targetRepo(displayRepo)
                    .message("Offline delivery recorded for GitHub automation repo B (connect GitHub PAT in Integrations or set AUTOCASE_GITHUB_*)")
                    .build();
        }

        try {
            String api = trimSlash(properties.getGithub().getApiUrl()) + "/repos/" + ownerRepo;
            String baseSha = fetchRefSha(api, "heads/" + targetBranch, token);

            // Create branch ref
            Map<String, Object> refBody = Map.of(
                    "ref", "refs/heads/" + branch,
                    "sha", baseSha
            );
            HttpResponse<String> refRes = sendWithToken(api + "/git/refs", "POST", objectMapper.writeValueAsString(refBody), token);
            if (refRes.statusCode() >= 300 && refRes.statusCode() != 422) {
                throw new IllegalStateException("GitHub create ref HTTP " + refRes.statusCode() + ": " + refRes.body());
            }

            for (GitLabClient.FileChange file : files) {
                String path = file.getPath();
                String contentB64 = Base64.getEncoder().encodeToString(
                        (file.getContent() != null ? file.getContent() : "").getBytes(StandardCharsets.UTF_8));
                Map<String, Object> putBody = new LinkedHashMap<>();
                putBody.put("message", commitMessage);
                putBody.put("content", contentB64);
                putBody.put("branch", branch);
                HttpResponse<String> putRes = sendWithToken(
                        api + "/contents/" + encodePath(path),
                        "PUT",
                        objectMapper.writeValueAsString(putBody),
                        token);
                if (putRes.statusCode() >= 300) {
                    throw new IllegalStateException("GitHub content put HTTP " + putRes.statusCode() + ": " + putRes.body());
                }
            }
            if (files == null || files.isEmpty()) {
                String path = "docs/autocase/" + ticket.toLowerCase(Locale.ROOT) + ".md";
                String contentB64 = Base64.getEncoder().encodeToString(
                        ("# AutoCase delivery for " + ticket + "\n\n" + commitMessage + "\n")
                                .getBytes(StandardCharsets.UTF_8));
                Map<String, Object> putBody = Map.of(
                        "message", commitMessage,
                        "content", contentB64,
                        "branch", branch
                );
                sendWithToken(api + "/contents/" + encodePath(path), "PUT", objectMapper.writeValueAsString(putBody), token);
            }

            Map<String, Object> prBody = Map.of(
                    "title", commitMessage,
                    "head", branch,
                    "base", targetBranch,
                    "body", "Created by AutoCase AI for " + ticket + " (automation repo B)"
            );
            HttpResponse<String> prRes = sendWithToken(api + "/pulls", "POST", objectMapper.writeValueAsString(prBody), token);
            String prUrl;
            String sha = "";
            if (prRes.statusCode() >= 300) {
                prUrl = "https://github.com/" + ownerRepo + "/pulls";
                log.warn("GitHub PR create returned {}: {}", prRes.statusCode(), prRes.body());
            } else {
                JsonNode prJson = objectMapper.readTree(prRes.body());
                prUrl = prJson.path("html_url").asText("");
                sha = prJson.path("head").path("sha").asText("");
            }

            return GitLabClient.DeliveryResult.builder()
                    .live(true)
                    .status("DELIVERED")
                    .branchName(branch)
                    .commitSha(sha)
                    .commitMessage(commitMessage)
                    .mergeRequestUrl(prUrl)
                    .targetRepo(displayRepo)
                    .message("Live GitHub branch + PR created on automation repo B")
                    .build();
        } catch (Exception ex) {
            log.error("GitHub live delivery failed: {}", ex.getMessage());
            return GitLabClient.DeliveryResult.builder()
                    .live(false)
                    .status("FAILED")
                    .branchName(branch)
                    .commitMessage(commitMessage)
                    .mergeRequestUrl("")
                    .targetRepo(displayRepo)
                    .message("Live GitHub delivery failed: " + ex.getMessage())
                    .build();
        }
    }

    public Map<String, Object> fetchLatestCommit(String ownerRepo, String branch) throws Exception {
        String ref = branch != null && !branch.isBlank() ? branch : properties.getGithub().getDefaultBranch();
        String url = trimSlash(properties.getGithub().getApiUrl()) + "/repos/" + ownerRepo
                + "/commits?sha=" + URLEncoder.encode(ref, StandardCharsets.UTF_8) + "&per_page=1";
        HttpResponse<String> response = send(url, "GET", null);
        if (response.statusCode() >= 300) {
            throw new IllegalStateException("GitHub commits HTTP " + response.statusCode());
        }
        JsonNode arr = objectMapper.readTree(response.body());
        if (!arr.isArray() || arr.size() == 0) {
            throw new IllegalStateException("No commits on branch " + ref);
        }
        String sha = arr.get(0).path("sha").asText();
        Map<String, Object> diff = fetchCommitDiff(ownerRepo, sha);
        diff.put("live", true);
        diff.put("source", "LIVE_GITHUB");
        return diff;
    }

    public Map<String, Object> fetchCommitDiff(String ownerRepo, String sha) throws Exception {
        String url = trimSlash(properties.getGithub().getApiUrl()) + "/repos/" + ownerRepo + "/commits/"
                + URLEncoder.encode(sha, StandardCharsets.UTF_8);
        HttpResponse<String> response = send(url, "GET", null);
        if (response.statusCode() >= 300) {
            throw new IllegalStateException("GitHub commit HTTP " + response.statusCode());
        }
        JsonNode root = objectMapper.readTree(response.body());
        List<Map<String, Object>> files = new ArrayList<>();
        JsonNode filesNode = root.path("files");
        if (filesNode.isArray()) {
            for (JsonNode f : filesNode) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("path", f.path("filename").asText(""));
                row.put("status", f.path("status").asText("modified"));
                row.put("additions", f.path("additions").asInt(0));
                row.put("deletions", f.path("deletions").asInt(0));
                files.add(row);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sha", root.path("sha").asText(sha));
        out.put("shortSha", root.path("sha").asText(sha).substring(0, Math.min(8, sha.length())));
        out.put("message", root.path("commit").path("message").asText(""));
        out.put("author", root.path("commit").path("author").path("email").asText(
                root.path("commit").path("author").path("name").asText("")));
        out.put("files", files);
        out.put("live", true);
        out.put("source", "LIVE_GITHUB");
        return out;
    }

    public String inferOwnerRepoFromUrl(String repoUrl) {
        if (repoUrl == null || repoUrl.isBlank()) return null;
        String u = repoUrl.trim().replaceAll("\\.git$", "");
        int idx = u.indexOf("github.com/");
        if (idx >= 0) {
            String rest = u.substring(idx + "github.com/".length());
            String[] parts = rest.split("/");
            if (parts.length >= 2) return parts[0] + "/" + parts[1];
        }
        try {
            URI uri = URI.create(u);
            String path = uri.getPath();
            if (path == null) return null;
            String cleaned = path.startsWith("/") ? path.substring(1) : path;
            String[] parts = cleaned.split("/");
            if (parts.length >= 2) return parts[0] + "/" + parts[1];
        } catch (Exception ignored) {
            // fall through
        }
        return null;
    }

    public static boolean looksLikeGitHub(String repoUrl) {
        if (repoUrl == null) return false;
        String u = repoUrl.toLowerCase(Locale.ROOT);
        return u.contains("github.com") || u.contains("github.");
    }

    private String resolveOwnerRepo(GitLabClient.DeliveryTarget target) {
        if (target != null && target.getGitlabProjectId() != null && !target.getGitlabProjectId().isBlank()) {
            // reused field stores owner/repo for GitHub projects too
            return target.getGitlabProjectId().trim();
        }
        if (target != null && target.getRepoUrl() != null) {
            String inferred = inferOwnerRepoFromUrl(target.getRepoUrl());
            if (inferred != null) return inferred;
        }
        return properties.getGithub().getRepository();
    }

    private String fetchRefSha(String api, String ref) throws Exception {
        return fetchRefSha(api, ref, properties.getGithub().getToken());
    }

    private String fetchRefSha(String api, String ref, String token) throws Exception {
        HttpResponse<String> res = sendWithToken(api + "/git/ref/" + ref, "GET", null, token);
        if (res.statusCode() >= 300) {
            throw new IllegalStateException("GitHub ref HTTP " + res.statusCode() + ": " + res.body());
        }
        return objectMapper.readTree(res.body()).path("object").path("sha").asText();
    }

    private HttpResponse<String> send(String url, String method, String body) throws Exception {
        return sendWithToken(url, method, body, properties.getGithub().getToken());
    }

    private HttpResponse<String> sendWithToken(String url, String method, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(60))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("Content-Type", "application/json");
        if ("POST".equalsIgnoreCase(method)) {
            builder.POST(HttpRequest.BodyPublishers.ofString(body != null ? body : "{}"));
        } else if ("PUT".equalsIgnoreCase(method)) {
            builder.PUT(HttpRequest.BodyPublishers.ofString(body != null ? body : "{}"));
        } else {
            builder.GET();
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private Map<String, Object> offlineIssue(String issueNumber) {
        String id = issueNumber == null || issueNumber.isBlank() ? "8" : issueNumber.replace("#", "");
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("id", id);
        issue.put("title", "Dual-repo wizard – source A analyze, automation B delivery");
        issue.put("description",
                "Implement Create Automation intake for linked repos.\n"
                        + "- Show source repo A and automation repo B\n"
                        + "- Optional source-commit analysis\n"
                        + "- Deliver PR only to automation repo B\n"
                        + "Linked issue #" + id);
        issue.put("state", "open");
        issue.put("webUrl", "https://github.com/autocase/autocase-web-automation/issues/" + id);
        issue.put("source", "OFFLINE_GITHUB");
        return issue;
    }

    private List<Map<String, String>> offlineRepos() {
        return List.of(
                Map.of(
                        "id", "1",
                        "name", "autocase-web",
                        "fullName", "autocase/autocase-web",
                        "url", "https://github.com/autocase/autocase-web.git",
                        "htmlUrl", "https://github.com/autocase/autocase-web",
                        "defaultBranch", "main",
                        "private", "false",
                        "description", "Sample source app (offline)",
                        "source", "OFFLINE_GITHUB"
                ),
                Map.of(
                        "id", "2",
                        "name", "autocase-api",
                        "fullName", "autocase/autocase-api",
                        "url", "https://github.com/autocase/autocase-api.git",
                        "htmlUrl", "https://github.com/autocase/autocase-api",
                        "defaultBranch", "main",
                        "private", "false",
                        "description", "Sample API app (offline)",
                        "source", "OFFLINE_GITHUB"
                )
        );
    }

    private static String encodePath(String path) {
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(URLEncoder.encode(parts[i], StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private static String trimSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
