package com.example.autocase.integration;

import com.example.autocase.automation.GenerationDetailDto;
import com.example.autocase.automation.GenerationPipelineService;
import com.example.autocase.common.ApiResponse;
import com.example.autocase.project.Project;
import com.example.autocase.project.ProjectRepository;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
@RestController
@RequestMapping("/api/webhooks")
@RequiredArgsConstructor
public class GithubWebhookController {

    private final IntegrationProperties integrationProperties;
    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final GenerationPipelineService generationPipelineService;
    private final GitHubClient gitHubClient;

    @PostMapping("/github")
    public ResponseEntity<ApiResponse<Map<String, Object>>> githubPush(
            @RequestHeader(value = "X-GitHub-Event", required = false) String event,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody String rawBody
    ) throws Exception {
        String secret = integrationProperties.getGithub().getWebhookSecret();
        if (secret != null && !secret.isBlank()) {
            if (signature == null || !signatureValid(secret, rawBody, signature)) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(ApiResponse.error("Invalid GitHub webhook signature"));
            }
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = new tools.jackson.databind.ObjectMapper().readValue(rawBody, Map.class);

        if (event != null && !"push".equalsIgnoreCase(event)) {
            Map<String, Object> ignored = new LinkedHashMap<>();
            ignored.put("ignored", true);
            ignored.put("event", event);
            return ResponseEntity.ok(ApiResponse.ok(ignored, "Ignored non-push event"));
        }

        String repoHttp = extractRepoUrl(payload);
        String commitSha = extractCommitSha(payload);
        Project project = resolveProject(payload, repoHttp).orElse(null);
        if (project == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(
                    "No AutoCase project linked to source repo: " + repoHttp));
        }

        User actor = project.getOwner() != null
                ? project.getOwner()
                : userRepository.findAll().stream().findFirst().orElse(null);
        if (actor == null) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error("No system user available to own generation"));
        }

        GenerationDetailDto detail = generationPipelineService.createFromSourceCommit(
                project, actor, commitSha, "COMMIT_WEBHOOK");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("generationId", detail.getId());
        body.put("status", detail.getStatus());
        body.put("projectKey", project.getProjectKey());
        body.put("provider", "GITHUB");
        body.put("sourceRepo", project.resolveSourceRepoUrl());
        body.put("automationRepo", project.resolveAutomationRepoUrl());
        body.put("sourceCommitSha", detail.getSourceCommitSha());
        body.put("title", detail.getTitle());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(body, "Generation draft created from GitHub source commit"));
    }

    @PostMapping("/github/simulate-push")
    public ResponseEntity<ApiResponse<Map<String, Object>>> simulatePush(
            @RequestParam(defaultValue = "ACWEB") String projectKey,
            @RequestParam(required = false) String commitSha
    ) throws Exception {
        Project project = projectRepository.findByProjectKeyIgnoreCase(projectKey).orElse(null);
        if (project == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("Project not found: " + projectKey));
        }
        String ownerRepo = Optional.ofNullable(gitHubClient.inferOwnerRepoFromUrl(project.resolveSourceRepoUrl()))
                .orElse("autocase/autocase-web");
        String repoUrl = project.resolveSourceRepoUrl() != null
                ? project.resolveSourceRepoUrl()
                : "https://github.com/autocase/autocase-web.git";
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ref", "refs/heads/" + project.resolveSourceBranch());
        payload.put("repository", Map.of(
                "full_name", ownerRepo,
                "clone_url", repoUrl,
                "html_url", repoUrl.replaceAll("\\.git$", "")
        ));
        if (commitSha != null && !commitSha.isBlank()) {
            payload.put("after", commitSha);
            payload.put("head_commit", Map.of("id", commitSha, "message", "feat: source change on app repo A"));
        }
        String raw = new tools.jackson.databind.ObjectMapper().writeValueAsString(payload);
        return githubPush("push", null, raw);
    }

    private boolean signatureValid(String secret, String body, String signatureHeader) throws Exception {
        String expected = "sha256=" + hmacSha256Hex(secret, body);
        return expected.equalsIgnoreCase(signatureHeader.trim());
    }

    private String hmacSha256Hex(String secret, String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] raw = mac.doFinal(body.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(raw);
    }

    private Optional<Project> resolveProject(Map<String, Object> payload, String repoHttp) {
        Object repoNode = payload.get("repository");
        if (repoNode instanceof Map<?, ?> map) {
            Object fullName = map.get("full_name");
            if (fullName != null) {
                Optional<Project> byId = projectRepository.findFirstBySourceGitlabProjectIdIgnoreCase(String.valueOf(fullName));
                if (byId.isPresent()) return byId;
            }
        }
        if (repoHttp != null) {
            Optional<Project> byUrl = projectRepository.findFirstBySourceRepoUrlIgnoreCase(repoHttp);
            if (byUrl.isPresent()) return byUrl;
            String normalized = repoHttp.replaceAll("\\.git$", "");
            byUrl = projectRepository.findFirstBySourceRepoUrlIgnoreCase(normalized);
            if (byUrl.isPresent()) return byUrl;
            byUrl = projectRepository.findFirstBySourceRepoUrlIgnoreCase(normalized + ".git");
            if (byUrl.isPresent()) return byUrl;
        }
        return Optional.empty();
    }

    private String extractRepoUrl(Map<String, Object> payload) {
        Object repoNode = payload.get("repository");
        if (repoNode instanceof Map<?, ?> map) {
            Object clone = map.get("clone_url");
            if (clone == null) clone = map.get("html_url");
            if (clone != null) return String.valueOf(clone);
        }
        return null;
    }

    private String extractCommitSha(Map<String, Object> payload) {
        Object after = payload.get("after");
        if (after != null && !"0000000000000000000000000000000000000000".equals(String.valueOf(after))) {
            return String.valueOf(after);
        }
        Object head = payload.get("head_commit");
        if (head instanceof Map<?, ?> map && map.get("id") != null) {
            return String.valueOf(map.get("id"));
        }
        Object commits = payload.get("commits");
        if (commits instanceof List<?> list && !list.isEmpty() && list.get(list.size() - 1) instanceof Map<?, ?> last) {
            Object id = last.get("id");
            if (id != null) return String.valueOf(id);
        }
        return null;
    }
}
