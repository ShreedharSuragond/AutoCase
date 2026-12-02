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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Inbound GitLab Push Hook on application repo A.
 * Creates a draft generation that will deliver tests into automation repo B.
 */
@Slf4j
@RestController
@RequestMapping("/api/webhooks")
@RequiredArgsConstructor
public class GitlabWebhookController {

    private final IntegrationProperties integrationProperties;
    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final GenerationPipelineService generationPipelineService;
    private final GitLabClient gitLabClient;

    @PostMapping("/gitlab")
    public ResponseEntity<ApiResponse<Map<String, Object>>> gitlabPush(
            @RequestHeader(value = "X-Gitlab-Token", required = false) String token,
            @RequestHeader(value = "X-Gitlab-Event", required = false) String event,
            @RequestBody Map<String, Object> payload
    ) {
        String expected = integrationProperties.getGitlab().getWebhookSecret();
        if (expected != null && !expected.isBlank()) {
            if (token == null || !expected.equals(token)) {
                return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                        .body(ApiResponse.error("Invalid webhook token"));
            }
        }

        String eventName = event != null ? event : String.valueOf(payload.getOrDefault("object_kind", "push"));
        if (!eventName.toLowerCase().contains("push") && !"push".equalsIgnoreCase(String.valueOf(payload.get("object_kind")))) {
            Map<String, Object> ignored = new LinkedHashMap<>();
            ignored.put("ignored", true);
            ignored.put("event", eventName);
            ignored.put("reason", "Only push events create generations");
            return ResponseEntity.ok(ApiResponse.ok(ignored, "Ignored non-push event"));
        }

        String repoHttp = extractRepoUrl(payload);
        String commitSha = extractCommitSha(payload);
        Project project = resolveProject(payload, repoHttp).orElse(null);
        if (project == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(
                    "No AutoCase project linked to source repo: " + repoHttp
                            + ". Set sourceRepoUrl / sourceGitlabProjectId on a project."));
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
        body.put("sourceRepo", project.resolveSourceRepoUrl());
        body.put("automationRepo", project.resolveAutomationRepoUrl());
        body.put("sourceCommitSha", detail.getSourceCommitSha());
        body.put("title", detail.getTitle());
        body.put("message", "Draft generation created from source commit — review scenarios then deliver to automation repo B");

        log.info("Webhook push mapped to generation {} for project {}", detail.getId(), project.getProjectKey());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(body, "Generation draft created from source commit"));
    }

    /** Local helper — simulate a push on source repo A without configuring GitLab webhooks. */
    @PostMapping({"/gitlab/simulate-push", "/gitlab/demo-push"})
    public ResponseEntity<ApiResponse<Map<String, Object>>> simulatePush(
            @RequestParam(defaultValue = "ACWEB") String projectKey,
            @RequestParam(required = false) String commitSha
    ) {
        Project project = projectRepository.findByProjectKeyIgnoreCase(projectKey).orElse(null);
        if (project == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("Project not found: " + projectKey));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("object_kind", "push");
        payload.put("project", Map.of(
                "path_with_namespace",
                Optional.ofNullable(gitLabClient.inferProjectPathFromUrl(project.resolveSourceRepoUrl()))
                        .orElse("autocase/autocase-web"),
                "http_url",
                project.resolveSourceRepoUrl() != null
                        ? project.resolveSourceRepoUrl()
                        : "https://gitlab.com/autocase/autocase-web.git"
        ));
        if (commitSha != null && !commitSha.isBlank()) {
            payload.put("checkout_sha", commitSha);
            payload.put("commits", List.of(Map.of("id", commitSha, "message", "feat: source change on app repo A")));
        }
        return gitlabPush(integrationProperties.getGitlab().getWebhookSecret(), "Push Hook", payload);
    }

    private Optional<Project> resolveProject(Map<String, Object> payload, String repoHttp) {
        Object projectNode = payload.get("project");
        if (projectNode instanceof Map<?, ?> map) {
            Object path = map.get("path_with_namespace");
            if (path != null) {
                Optional<Project> byId = projectRepository.findFirstBySourceGitlabProjectIdIgnoreCase(String.valueOf(path));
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
        Object projectNode = payload.get("project");
        if (projectNode instanceof Map<?, ?> map) {
            Object http = map.get("http_url");
            if (http == null) http = map.get("git_http_url");
            if (http == null) http = map.get("web_url");
            if (http != null) return String.valueOf(http);
        }
        Object repoNode = payload.get("repository");
        if (repoNode instanceof Map<?, ?> map) {
            Object url = map.get("git_http_url");
            if (url == null) url = map.get("url");
            if (url != null) return String.valueOf(url);
        }
        return null;
    }

    private String extractCommitSha(Map<String, Object> payload) {
        Object checkout = payload.get("checkout_sha");
        if (checkout != null && !String.valueOf(checkout).isBlank()) {
            return String.valueOf(checkout);
        }
        Object commits = payload.get("commits");
        if (commits instanceof List<?> list && !list.isEmpty() && list.get(list.size() - 1) instanceof Map<?, ?> last) {
            Object id = last.get("id");
            if (id != null) return String.valueOf(id);
        }
        Object after = payload.get("after");
        if (after != null && !"0000000000000000000000000000000000000000".equals(String.valueOf(after))) {
            return String.valueOf(after);
        }
        return null;
    }
}
