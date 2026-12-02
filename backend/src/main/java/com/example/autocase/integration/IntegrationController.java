package com.example.autocase.integration;

import com.example.autocase.auth.UserPrincipal;
import com.example.autocase.common.ApiResponse;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/integrations")
@RequiredArgsConstructor
public class IntegrationController {

    private static final Set<String> PROVIDERS = Set.of("JIRA", "GITLAB", "GITHUB");

    private final IntegrationRepository integrationRepository;
    private final IntegrationProperties properties;
    private final JiraClient jiraClient;
    private final GitLabClient gitLabClient;
    private final GitHubClient gitHubClient;

    @Value("${autocase.public-base-url:http://localhost:8080}")
    private String publicBaseUrl;

    @GetMapping
    public ResponseEntity<ApiResponse<List<IntegrationDto>>> list(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        ensureDefaults(principal.getEmail());
        List<IntegrationDto> list = integrationRepository
                .findByUserEmailIgnoreCaseOrderByProviderAsc(principal.getEmail())
                .stream()
                .map(this::toDto)
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(list));
    }

    /**
     * Connect always sends the user to the provider login page (OAuth when configured,
     * otherwise the public sign-in URL so they can still log in).
     */
    @PostMapping("/{provider}/connect")
    public ResponseEntity<ApiResponse<IntegrationDto>> connect(
            @PathVariable String provider,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        String normalized = provider.trim().toUpperCase();
        if (!PROVIDERS.contains(normalized)) {
            return ResponseEntity.badRequest().body(ApiResponse.error("Unsupported provider"));
        }

        Integration integration = integrationRepository
                .findByUserEmailIgnoreCaseAndProviderIgnoreCase(principal.getEmail(), normalized)
                .orElseGet(() -> Integration.builder()
                        .userEmail(principal.getEmail())
                        .provider(normalized)
                        .status("DISCONNECTED")
                        .build());

        String loginUrl = resolveLoginUrl(normalized);
        boolean oauth = isOauthLive(normalized);

        IntegrationDto dto = IntegrationDto.builder()
                .id(integration.getId())
                .provider(normalized)
                .status(integration.getStatus())
                .siteUrl(defaultSiteUrl(normalized))
                .displayName(displayName(normalized))
                .demoAccount(principal.getEmail())
                .mode(oauth ? "OAUTH" : "LOGIN")
                .live(oauth || isLive(normalized))
                .oauthLoginUrl(loginUrl)
                .updatedAt(integration.getUpdatedAt() != null ? integration.getUpdatedAt().toString() : null)
                .build();

        String msg = oauth
                ? "Redirecting to " + normalized + " login…"
                : "Opening " + normalized + " login. Set OAuth client id/secret for a full Connect callback.";
        return ResponseEntity.ok(ApiResponse.ok(dto, msg));
    }

    @PostMapping("/{provider}/disconnect")
    public ResponseEntity<ApiResponse<IntegrationDto>> disconnect(
            @PathVariable String provider,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        String normalized = provider.trim().toUpperCase();
        Integration integration = integrationRepository
                .findByUserEmailIgnoreCaseAndProviderIgnoreCase(principal.getEmail(), normalized)
                .orElse(null);
        if (integration == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("Integration not found"));
        }
        integration.setStatus("DISCONNECTED");
        integration.setAccessToken(null);
        integration.setExternalLogin(null);
        integration.setExternalId(null);
        Integration saved = integrationRepository.save(integration);
        return ResponseEntity.ok(ApiResponse.ok(toDto(saved), normalized + " disconnected"));
    }

    @GetMapping("/jira/tickets/{ticketId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> fetchJiraTicket(
            @PathVariable String ticketId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        try {
            return ResponseEntity.ok(ApiResponse.ok(
                    jiraClient.fetchTicket(ticketId, jiraCredentialsFor(principal.getEmail())),
                    "Loaded from Jira"
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    /** Search / list recent Jira issues for the connected account. */
    @GetMapping("/jira/tickets")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> searchJiraTickets(
            @RequestParam(required = false) String q,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        try {
            return ResponseEntity.ok(ApiResponse.ok(
                    jiraClient.searchTickets(q, jiraCredentialsFor(principal.getEmail()))
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    /**
     * Connect Jira with site URL + Atlassian email + API token (no OAuth app required).
     * Create a token at https://id.atlassian.com/manage-profile/security/api-tokens
     */
    @PostMapping("/jira/connect-token")
    public ResponseEntity<ApiResponse<IntegrationDto>> connectJiraToken(
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        String siteUrl = body.getOrDefault("siteUrl", "").trim();
        String email = body.getOrDefault("email", "").trim();
        String apiToken = body.getOrDefault("apiToken", "").trim();
        if (siteUrl.isBlank() || email.isBlank() || apiToken.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(ApiResponse.error("siteUrl, email, and apiToken are required"));
        }

        try {
            siteUrl = JiraClient.normalizeAtlassianSiteUrl(siteUrl);
            var verified = jiraClient.verifyConnection(JiraClient.JiraCredentials.basic(siteUrl, email, apiToken));
            Integration integration = integrationRepository
                    .findByUserEmailIgnoreCaseAndProviderIgnoreCase(principal.getEmail(), "JIRA")
                    .orElseGet(() -> Integration.builder()
                            .userEmail(principal.getEmail())
                            .provider("JIRA")
                            .build());
            integration.setStatus("CONNECTED");
            integration.setSiteUrl(String.valueOf(verified.getOrDefault("siteUrl", siteUrl)));
            integration.setAccessToken(apiToken);
            integration.setExternalLogin(email);
            integration.setExternalId(null); // Basic auth path (not OAuth cloud id)
            integration.setDemoAccount(email);
            integration.setDisplayName("Jira · " + verified.getOrDefault("displayName", email));
            Integration saved = integrationRepository.save(integration);
            return ResponseEntity.ok(ApiResponse.ok(toDto(saved), "Jira connected with API token"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    /**
     * Connect GitHub with a Personal Access Token (no OAuth app required).
     * Create at https://github.com/settings/tokens (classic: repo scope, or fine-grained: Contents/Metadata).
     */
    @PostMapping("/github/connect-token")
    public ResponseEntity<ApiResponse<IntegrationDto>> connectGithubToken(
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        String apiToken = body.getOrDefault("apiToken", body.getOrDefault("token", "")).trim();
        if (apiToken.isBlank()) {
            return ResponseEntity.badRequest().body(ApiResponse.error("GitHub personal access token is required"));
        }
        try {
            var verified = gitHubClient.verifyToken(apiToken);
            Integration integration = integrationRepository
                    .findByUserEmailIgnoreCaseAndProviderIgnoreCase(principal.getEmail(), "GITHUB")
                    .orElseGet(() -> Integration.builder()
                            .userEmail(principal.getEmail())
                            .provider("GITHUB")
                            .build());
            String login = String.valueOf(verified.getOrDefault("login", ""));
            integration.setStatus("CONNECTED");
            integration.setAccessToken(apiToken);
            integration.setExternalId("PAT");
            integration.setExternalLogin(login);
            integration.setDemoAccount(login);
            integration.setSiteUrl(String.valueOf(verified.getOrDefault("siteUrl", "https://github.com/" + login)));
            integration.setDisplayName(login.isBlank() ? "GitHub (PAT)" : "GitHub @" + login);
            Integration saved = integrationRepository.save(integration);
            return ResponseEntity.ok(ApiResponse.ok(toDto(saved), "GitHub connected with personal access token"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    /**
     * Connect GitLab with a Personal Access Token (no OAuth app required).
     * Create at https://gitlab.com/-/user_settings/personal_access_tokens (scopes: api or read_api).
     */
    @PostMapping("/gitlab/connect-token")
    public ResponseEntity<ApiResponse<IntegrationDto>> connectGitlabToken(
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        String apiToken = body.getOrDefault("apiToken", body.getOrDefault("token", "")).trim();
        String siteUrl = body.getOrDefault("siteUrl", body.getOrDefault("baseUrl", "")).trim();
        if (apiToken.isBlank()) {
            return ResponseEntity.badRequest().body(ApiResponse.error("GitLab personal access token is required"));
        }
        try {
            String base = GitLabClient.normalizeGitlabBaseUrl(siteUrl);
            var verified = gitLabClient.verifyToken(apiToken, base);
            Integration integration = integrationRepository
                    .findByUserEmailIgnoreCaseAndProviderIgnoreCase(principal.getEmail(), "GITLAB")
                    .orElseGet(() -> Integration.builder()
                            .userEmail(principal.getEmail())
                            .provider("GITLAB")
                            .build());
            String login = String.valueOf(verified.getOrDefault("login", ""));
            integration.setStatus("CONNECTED");
            integration.setAccessToken(apiToken);
            integration.setExternalId("PAT");
            integration.setExternalLogin(login);
            integration.setDemoAccount(login);
            integration.setSiteUrl(String.valueOf(verified.getOrDefault("siteUrl", base + "/" + login)));
            integration.setDisplayName(login.isBlank() ? "GitLab (PAT)" : "GitLab @" + login);
            Integration saved = integrationRepository.save(integration);
            return ResponseEntity.ok(ApiResponse.ok(toDto(saved), "GitLab connected with personal access token"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    @GetMapping("/gitlab/repositories")
    public ResponseEntity<ApiResponse<List<Map<String, String>>>> listGitlabRepos(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        return myGitlabRepos(principal);
    }

    @GetMapping("/gitlab/my-repos")
    public ResponseEntity<ApiResponse<List<Map<String, String>>>> myGitlabRepos(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        Integration gl = integrationRepository
                .findByUserEmailIgnoreCaseAndProviderIgnoreCase(principal.getEmail(), "GITLAB")
                .orElse(null);
        String token = gl != null ? gl.getAccessToken() : null;
        boolean linked = token != null && !token.isBlank();
        String baseOverride = null;
        Boolean preferPrivate = null;
        if (gl != null && "PAT".equalsIgnoreCase(gl.getExternalId())) {
            preferPrivate = true;
            if (gl.getSiteUrl() != null && !gl.getSiteUrl().isBlank()) {
                try {
                    baseOverride = GitLabClient.normalizeGitlabBaseUrl(gl.getSiteUrl());
                } catch (IllegalArgumentException ignored) {
                    baseOverride = null;
                }
            }
        }
        List<Map<String, String>> repos = linked
                ? gitLabClient.listUserRepositories(token, baseOverride, preferPrivate)
                : List.of();
        return ResponseEntity.ok(ApiResponse.ok(
                repos,
                linked ? "GitLab projects for connected account" : "Connect GitLab with a personal access token to load projects"
        ));
    }

    @GetMapping("/gitlab/issues/{issueId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> fetchGitlabIssue(
            @PathVariable String issueId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        try {
            Integration gl = integrationRepository
                    .findByUserEmailIgnoreCaseAndProviderIgnoreCase(principal.getEmail(), "GITLAB")
                    .orElse(null);
            String token = gl != null ? gl.getAccessToken() : null;
            String baseOverride = null;
            Boolean preferPrivate = null;
            if (gl != null && "PAT".equalsIgnoreCase(gl.getExternalId())) {
                preferPrivate = true;
                if (gl.getSiteUrl() != null && !gl.getSiteUrl().isBlank()) {
                    try {
                        baseOverride = GitLabClient.normalizeGitlabBaseUrl(gl.getSiteUrl());
                    } catch (IllegalArgumentException ignored) {
                        baseOverride = null;
                    }
                }
            }
            return ResponseEntity.ok(ApiResponse.ok(
                    gitLabClient.fetchIssue(issueId, token, baseOverride, preferPrivate),
                    "Loaded from GitLab"
            ));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    @GetMapping("/github/repositories")
    public ResponseEntity<ApiResponse<List<Map<String, String>>>> listGithubRepos(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        return myGithubRepos(principal);
    }

    @GetMapping("/github/issues/{issueId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> fetchGithubIssue(
            @PathVariable String issueId,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        String token = userToken(principal.getEmail(), "GITHUB");
        return ResponseEntity.ok(ApiResponse.ok(gitHubClient.fetchIssue(issueId, token)));
    }

    /** Repos for the signed-in user after Login with GitHub (OAuth token). */
    @GetMapping("/github/my-repos")
    public ResponseEntity<ApiResponse<List<Map<String, String>>>> myGithubRepos(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        String token = userToken(principal.getEmail(), "GITHUB");
        List<Map<String, String>> repos = gitHubClient.listUserRepositories(token);
        boolean linked = token != null && !token.isBlank();
        return ResponseEntity.ok(ApiResponse.ok(
                repos,
                linked ? "GitHub repos for connected account" : "Connect GitHub with a personal access token to load repositories"
        ));
    }

    /** Branches for a GitHub repo (fullName = owner/repo). */
    @GetMapping("/github/branches")
    public ResponseEntity<ApiResponse<List<Map<String, String>>>> githubBranches(
            @RequestParam String fullName,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) return unauthorized();
        if (fullName == null || fullName.isBlank() || !fullName.contains("/")) {
            return ResponseEntity.badRequest().body(ApiResponse.error("fullName must be owner/repo"));
        }
        String token = userToken(principal.getEmail(), "GITHUB");
        return ResponseEntity.ok(ApiResponse.ok(gitHubClient.listBranches(fullName.trim(), token)));
    }

    private String userToken(String email, String provider) {
        return integrationRepository
                .findByUserEmailIgnoreCaseAndProviderIgnoreCase(email, provider)
                .map(Integration::getAccessToken)
                .filter(t -> t != null && !t.isBlank())
                .orElse(null);
    }

    private JiraClient.JiraCredentials jiraCredentialsFor(String email) {
        Integration jira = integrationRepository
                .findByUserEmailIgnoreCaseAndProviderIgnoreCase(email, "JIRA")
                .orElse(null);
        if (jira == null || jira.getAccessToken() == null || jira.getAccessToken().isBlank()) {
            return null; // fall through to env credentials inside JiraClient
        }
        String token = jira.getAccessToken();
        String cloudId = jira.getExternalId();
        if (cloudId != null && !cloudId.isBlank()) {
            return JiraClient.JiraCredentials.oauth(token, cloudId);
        }
        String site = jira.getSiteUrl();
        String login = jira.getExternalLogin();
        if (site != null && !site.isBlank() && login != null && !login.isBlank()) {
            return JiraClient.JiraCredentials.basic(site, login, token);
        }
        return null;
    }

    private void ensureDefaults(String email) {
        for (String provider : List.of("JIRA", "GITLAB", "GITHUB")) {
            var existing = integrationRepository.findByUserEmailIgnoreCaseAndProviderIgnoreCase(email, provider);
            if (existing.isEmpty()) {
                integrationRepository.save(Integration.builder()
                        .userEmail(email)
                        .provider(provider)
                        .status("DISCONNECTED")
                        .displayName(displayName(provider))
                        .siteUrl(defaultSiteUrl(provider))
                        .build());
            } else {
                // Fix false "CONNECTED" rows that never stored a user OAuth token
                Integration row = existing.get();
                boolean hasToken = row.getAccessToken() != null && !row.getAccessToken().isBlank();
                if ("CONNECTED".equalsIgnoreCase(row.getStatus()) && !hasToken) {
                    row.setStatus("DISCONNECTED");
                    if (row.getDisplayName() == null || row.getDisplayName().isBlank()) {
                        row.setDisplayName(displayName(provider));
                    }
                    integrationRepository.save(row);
                }
            }
        }
    }

    private boolean isLive(String provider) {
        return switch (provider.toUpperCase()) {
            case "JIRA" -> jiraClient.isLive() || properties.getJira().isOauthLive();
            case "GITHUB" -> gitHubClient.isLive() || properties.getGithub().isOauthLive();
            default -> gitLabClient.isLive() || properties.getGitlab().isOauthLive();
        };
    }

    private boolean isOauthLive(String provider) {
        return switch (provider.toUpperCase()) {
            case "JIRA" -> properties.getJira().isOauthLive();
            case "GITHUB" -> properties.getGithub().isOauthLive();
            case "GITLAB" -> properties.getGitlab().isOauthLive();
            default -> false;
        };
    }

    /** Spring OAuth start URL when configured; empty when OAuth app is not enabled. */
    private String resolveLoginUrl(String provider) {
        String base = trimPublicBase(publicBaseUrl);
        return switch (provider.toUpperCase()) {
            case "GITHUB" -> properties.getGithub().isOauthLive()
                    ? base + "/oauth2/authorization/github"
                    : "";
            case "GITLAB" -> properties.getGitlab().isOauthLive()
                    ? base + "/oauth2/authorization/gitlab"
                    : "";
            case "JIRA" -> properties.getJira().isOauthLive()
                    ? base + "/oauth2/authorization/jira"
                    : "";
            default -> "";
        };
    }

    private static String trimPublicBase(String url) {
        if (url == null || url.isBlank()) return "http://localhost:8080";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String defaultSiteUrl(String provider) {
        return switch (provider.toUpperCase()) {
            case "GITHUB" -> "https://github.com";
            case "GITLAB" -> trimSlash(properties.getGitlab().getBaseUrl());
            case "JIRA" -> {
                String base = properties.getJira().getBaseUrl();
                yield (base != null && !base.isBlank()) ? base : "https://id.atlassian.com";
            }
            default -> "";
        };
    }

    private String displayName(String provider) {
        return switch (provider.toUpperCase()) {
            case "GITHUB" -> "GitHub";
            case "GITLAB" -> "GitLab";
            case "JIRA" -> "Jira";
            default -> provider;
        };
    }

    private static String trimSlash(String url) {
        if (url == null || url.isBlank()) return "https://gitlab.com";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private IntegrationDto toDto(Integration i) {
        boolean linked = i.getAccessToken() != null && !i.getAccessToken().isBlank();
        String status = linked ? "CONNECTED" : "DISCONNECTED";
        String mode;
        if (!linked) {
            mode = isOauthLive(i.getProvider()) ? "OAUTH_READY" : "OFFLINE";
        } else if ("PAT".equalsIgnoreCase(i.getExternalId())
                || ("JIRA".equalsIgnoreCase(i.getProvider())
                && (i.getExternalId() == null || i.getExternalId().isBlank()))) {
            mode = "API_TOKEN";
        } else {
            mode = "OAUTH";
        }
        return IntegrationDto.builder()
                .id(i.getId())
                .provider(i.getProvider())
                .status(status)
                .siteUrl(i.getSiteUrl())
                .displayName(i.getDisplayName() != null ? i.getDisplayName() : displayName(i.getProvider()))
                .demoAccount(i.getExternalLogin() != null ? i.getExternalLogin() : i.getDemoAccount())
                .mode(mode)
                .live(linked)
                .oauthLoginUrl(resolveLoginUrl(i.getProvider()))
                .updatedAt(i.getUpdatedAt() != null ? i.getUpdatedAt().toString() : null)
                .build();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private <T> ResponseEntity<ApiResponse<T>> unauthorized() {
        return (ResponseEntity) ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error("Authentication required"));
    }

    @Data
    @Builder
    public static class IntegrationDto {
        private java.util.UUID id;
        private String provider;
        private String status;
        private String siteUrl;
        private String displayName;
        private String demoAccount;
        private String mode;
        private boolean live;
        private String oauthLoginUrl;
        private String updatedAt;
    }
}
