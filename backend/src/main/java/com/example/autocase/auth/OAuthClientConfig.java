package com.example.autocase.auth;

import com.example.autocase.integration.IntegrationProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;

import java.util.ArrayList;
import java.util.List;

/**
 * Registers Microsoft + GitHub / GitLab / Jira OAuth apps when credentials are set.
 */
@Configuration
@ConditionalOnExpression(
        "("
                + "T(org.springframework.util.StringUtils).hasText('${autocase.integrations.sso.client-id:}') "
                + "and T(org.springframework.util.StringUtils).hasText('${autocase.integrations.sso.client-secret:}')"
                + ") or ("
                + "T(org.springframework.util.StringUtils).hasText('${autocase.integrations.github.oauth-client-id:}') "
                + "and T(org.springframework.util.StringUtils).hasText('${autocase.integrations.github.oauth-client-secret:}')"
                + ") or ("
                + "T(org.springframework.util.StringUtils).hasText('${autocase.integrations.gitlab.oauth-client-id:}') "
                + "and T(org.springframework.util.StringUtils).hasText('${autocase.integrations.gitlab.oauth-client-secret:}')"
                + ") or ("
                + "T(org.springframework.util.StringUtils).hasText('${autocase.integrations.jira.oauth-client-id:}') "
                + "and T(org.springframework.util.StringUtils).hasText('${autocase.integrations.jira.oauth-client-secret:}')"
                + ")"
)
public class OAuthClientConfig {

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository(IntegrationProperties properties) {
        List<ClientRegistration> registrations = new ArrayList<>();
        if (properties.getSso().isLive()) {
            registrations.add(microsoftRegistration(properties));
        }
        if (properties.getGithub().isOauthLive()) {
            registrations.add(githubRegistration(properties));
        }
        if (properties.getGitlab().isOauthLive()) {
            registrations.add(gitlabRegistration(properties));
        }
        if (properties.getJira().isOauthLive()) {
            registrations.add(jiraRegistration(properties));
        }
        if (registrations.isEmpty()) {
            throw new IllegalStateException("OAuth enabled but no client registrations configured");
        }
        return new InMemoryClientRegistrationRepository(registrations);
    }

    @Bean
    public OAuth2AuthorizedClientService authorizedClientService(ClientRegistrationRepository repo) {
        return new InMemoryOAuth2AuthorizedClientService(repo);
    }

    private static ClientRegistration microsoftRegistration(IntegrationProperties properties) {
        IntegrationProperties.Sso sso = properties.getSso();
        String tenant = (sso.getTenantId() == null || sso.getTenantId().isBlank()) ? "common" : sso.getTenantId().trim();
        String base = "https://login.microsoftonline.com/" + tenant + "/oauth2/v2.0";
        return ClientRegistration.withRegistrationId("microsoft")
                .clientId(sso.getClientId())
                .clientSecret(sso.getClientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("openid", "profile", "email", "offline_access")
                .authorizationUri(base + "/authorize")
                .tokenUri(base + "/token")
                .jwkSetUri("https://login.microsoftonline.com/" + tenant + "/discovery/v2.0/keys")
                .userInfoUri("https://graph.microsoft.com/oidc/userinfo")
                .userNameAttributeName(IdTokenClaimNames.SUB)
                .clientName(sso.getProviderName() == null || sso.getProviderName().isBlank()
                        ? "Microsoft"
                        : sso.getProviderName())
                .build();
    }

    private static ClientRegistration githubRegistration(IntegrationProperties properties) {
        IntegrationProperties.Github gh = properties.getGithub();
        return ClientRegistration.withRegistrationId("github")
                .clientId(gh.getOauthClientId())
                .clientSecret(gh.getOauthClientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("read:user", "user:email", "repo")
                .authorizationUri("https://github.com/login/oauth/authorize")
                .tokenUri("https://github.com/login/oauth/access_token")
                .userInfoUri("https://api.github.com/user")
                .userNameAttributeName("id")
                .clientName("GitHub")
                .build();
    }

    private static ClientRegistration gitlabRegistration(IntegrationProperties properties) {
        IntegrationProperties.Gitlab gl = properties.getGitlab();
        String base = trimSlash(gl.getBaseUrl() == null || gl.getBaseUrl().isBlank()
                ? "https://gitlab.com"
                : gl.getBaseUrl());
        return ClientRegistration.withRegistrationId("gitlab")
                .clientId(gl.getOauthClientId())
                .clientSecret(gl.getOauthClientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("read_user", "read_api", "api")
                .authorizationUri(base + "/oauth/authorize")
                .tokenUri(base + "/oauth/token")
                .userInfoUri(base + "/api/v4/user")
                .userNameAttributeName("id")
                .clientName("GitLab")
                .build();
    }

    private static ClientRegistration jiraRegistration(IntegrationProperties properties) {
        IntegrationProperties.Jira jira = properties.getJira();
        return ClientRegistration.withRegistrationId("jira")
                .clientId(jira.getOauthClientId())
                .clientSecret(jira.getOauthClientSecret())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .scope("read:me", "read:jira-work", "write:jira-work", "offline_access")
                .authorizationUri("https://auth.atlassian.com/authorize?audience=api.atlassian.com&prompt=consent")
                .tokenUri("https://auth.atlassian.com/oauth/token")
                .userInfoUri("https://api.atlassian.com/me")
                .userNameAttributeName("account_id")
                .clientName("Jira")
                .build();
    }

    private static String trimSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
