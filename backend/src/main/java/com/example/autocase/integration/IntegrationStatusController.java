package com.example.autocase.integration;

import com.example.autocase.ai.AiGenerationService;
import com.example.autocase.common.ApiResponse;
import com.example.autocase.notification.EmailNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/integrations")
@RequiredArgsConstructor
public class IntegrationStatusController {

    private final IntegrationProperties properties;
    private final JiraClient jiraClient;
    private final GitLabClient gitLabClient;
    private final GitHubClient gitHubClient;
    private final AiGenerationService aiGenerationService;
    private final EmailNotificationService emailNotificationService;

    @Value("${autocase.public-base-url:http://localhost:8080}")
    private String publicBaseUrl;

    @GetMapping("/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> status() {
        String base = trimPublicBase(publicBaseUrl);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("jira", Map.of(
                "live", jiraClient.isLive() || properties.getJira().isOauthLive(),
                "mode", jiraClient.isLive() ? "LIVE" : (properties.getJira().isOauthLive() ? "OAUTH" : "OFFLINE"),
                "oauthLive", properties.getJira().isOauthLive(),
                "loginUrl", properties.getJira().isOauthLive()
                        ? base + "/oauth2/authorization/jira"
                        : ""
        ));
        data.put("gitlab", Map.of(
                "live", gitLabClient.isLive() || properties.getGitlab().isOauthLive(),
                "mode", gitLabClient.isLive() ? "LIVE" : (properties.getGitlab().isOauthLive() ? "OAUTH" : "OFFLINE"),
                "oauthLive", properties.getGitlab().isOauthLive(),
                "loginUrl", properties.getGitlab().isOauthLive()
                        ? base + "/oauth2/authorization/gitlab"
                        : ""
        ));
        data.put("github", Map.of(
                "live", gitHubClient.isLive() || properties.getGithub().isOauthLive(),
                "mode", gitHubClient.isLive() ? "LIVE" : (properties.getGithub().isOauthLive() ? "OAUTH" : "OFFLINE"),
                "oauthLive", properties.getGithub().isOauthLive(),
                "loginUrl", properties.getGithub().isOauthLive()
                        ? base + "/oauth2/authorization/github"
                        : ""
        ));
        data.put("ai", Map.of(
                "live", aiGenerationService.isLive(),
                "mode", aiGenerationService.modeLabel()
        ));
        data.put("email", Map.of(
                "live", emailNotificationService.isLive(),
                "mode", emailNotificationService.isLive() ? "LIVE" : "OFF"
        ));
        data.put("sso", Map.of(
                "live", properties.getSso().isLive(),
                "mode", properties.getSso().isLive() ? "LIVE" : "OFF",
                "providerName", properties.getSso().getProviderName() != null
                        ? properties.getSso().getProviderName()
                        : "Microsoft",
                "loginUrl", properties.getSso().isLive()
                        ? base + "/oauth2/authorization/microsoft"
                        : ""
        ));
        data.put("runner", Map.of(
                "enabled", properties.getRunner().isEnabled(),
                "externalCommand", properties.getRunner().hasExternalCommand()
        ));
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    private static String trimPublicBase(String url) {
        if (url == null || url.isBlank()) return "http://localhost:8080";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
