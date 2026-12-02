package com.example.autocase.common;

import com.example.autocase.ai.AiGenerationService;
import com.example.autocase.integration.GitHubClient;
import com.example.autocase.integration.GitLabClient;
import com.example.autocase.integration.IntegrationProperties;
import com.example.autocase.integration.JiraClient;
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
@RequestMapping("/api/public")
@RequiredArgsConstructor
public class PublicStatusController {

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
        String base = trimSlash(publicBaseUrl);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("jiraLive", jiraClient.isLive());
        data.put("gitlabLive", gitLabClient.isLive());
        data.put("githubLive", gitHubClient.isLive());
        data.put("githubOauthLive", properties.getGithub().isOauthLive());
        data.put("githubLoginUrl", properties.getGithub().isOauthLive()
                ? base + "/oauth2/authorization/github"
                : "");
        data.put("gitlabOauthLive", properties.getGitlab().isOauthLive());
        data.put("gitlabLoginUrl", properties.getGitlab().isOauthLive()
                ? base + "/oauth2/authorization/gitlab"
                : "");
        data.put("jiraOauthLive", properties.getJira().isOauthLive());
        data.put("jiraLoginUrl", properties.getJira().isOauthLive()
                ? base + "/oauth2/authorization/jira"
                : "");
        data.put("aiLive", aiGenerationService.isLive());
        data.put("aiMode", aiGenerationService.modeLabel());
        data.put("emailLive", emailNotificationService.isLive());
        data.put("ssoLive", properties.getSso().isLive());
        data.put("ssoProviderName", properties.getSso().getProviderName() == null || properties.getSso().getProviderName().isBlank()
                ? "Microsoft"
                : properties.getSso().getProviderName());
        String microsoftUrl = properties.getSso().isLive()
                ? base + "/oauth2/authorization/microsoft"
                : "";
        data.put("ssoLoginUrl", microsoftUrl);
        data.put("microsoftLive", properties.getSso().isLive());
        data.put("microsoftLoginUrl", microsoftUrl);
        data.put("otpLoginEnabled", true);
        return ResponseEntity.ok(ApiResponse.ok(data));
    }

    private static String trimSlash(String url) {
        if (url == null || url.isBlank()) return "http://localhost:8080";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
