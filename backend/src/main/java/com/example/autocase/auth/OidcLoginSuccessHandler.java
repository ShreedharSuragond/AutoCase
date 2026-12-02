package com.example.autocase.auth;

import com.example.autocase.integration.Integration;
import com.example.autocase.integration.IntegrationProperties;
import com.example.autocase.integration.IntegrationRepository;
import com.example.autocase.integration.JiraClient;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Locale;

@Slf4j
@Component
@RequiredArgsConstructor
public class OidcLoginSuccessHandler implements AuthenticationSuccessHandler {

    private final UserRepository userRepository;
    private final JwtTokenProvider tokenProvider;
    private final IntegrationProperties integrationProperties;
    private final IntegrationRepository integrationRepository;
    private final ObjectProvider<OAuth2AuthorizedClientService> authorizedClientService;
    private final AccessProvisioningService accessProvisioningService;
    private final JiraClient jiraClient;

    @Value("${autocase.frontend-base-url:http://localhost:5173}")
    private String frontendBaseUrl;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String registrationId = null;
        if (authentication instanceof OAuth2AuthenticationToken oauthToken) {
            registrationId = oauthToken.getAuthorizedClientRegistrationId();
        }

        String provider = normalizeProvider(registrationId);
        String email = null;
        String name = null;
        String externalLogin = null;

        Object principal = authentication.getPrincipal();
        if (principal instanceof OidcUser oidcUser) {
            email = firstNonBlank(
                    oidcUser.getEmail(),
                    oidcUser.getPreferredUsername(),
                    stringAttr(oidcUser, "upn"),
                    stringAttr(oidcUser, "unique_name")
            );
            if (email != null && !email.contains("@")) {
                email = firstNonBlank(oidcUser.getEmail(), stringAttr(oidcUser, "upn"));
            }
            name = firstNonBlank(oidcUser.getFullName(), oidcUser.getPreferredUsername(), email);
        } else if (principal instanceof OAuth2User oauth2User) {
            email = firstNonBlank(
                    stringAttr(oauth2User, "email"),
                    nestedEmail(oauth2User)
            );
            name = firstNonBlank(
                    stringAttr(oauth2User, "name"),
                    stringAttr(oauth2User, "username"),
                    stringAttr(oauth2User, "login")
            );
            externalLogin = firstNonBlank(
                    stringAttr(oauth2User, "login"),
                    stringAttr(oauth2User, "username"),
                    stringAttr(oauth2User, "nickname")
            );
            if ((email == null || email.isBlank()) && externalLogin != null) {
                String domain = switch (provider) {
                    case "GITHUB" -> "users.noreply.github.com";
                    case "GITLAB" -> "users.noreply.gitlab.com";
                    case "JIRA" -> "users.noreply.atlassian.com";
                    default -> "users.noreply.oauth.local";
                };
                email = externalLogin.toLowerCase(Locale.ROOT) + "@" + domain;
            }
        }

        if (email == null || email.isBlank()) {
            response.sendRedirect("http://localhost:5173/?oauth=error");
            return;
        }

        // Prefer the already signed-in AutoCase user when Connect is used from Integrations
        User user = resolveExistingSessionUser(request);
        if (user == null) {
            String finalEmail = email.trim().toLowerCase(Locale.ROOT);
            String finalName = (name != null && !name.isBlank()) ? name : finalEmail;
            String team = provider != null
                    ? provider.substring(0, 1) + provider.substring(1).toLowerCase(Locale.ROOT) + " Users"
                    : "SSO Users";
            try {
                user = accessProvisioningService.provisionOrLoad(finalEmail, finalName, team);
            } catch (IllegalArgumentException denied) {
                response.sendRedirect("http://localhost:5173/?access=denied");
                return;
            }
        } else {
            user.setLastLoginAt(java.time.LocalDateTime.now());
            userRepository.save(user);
        }

        if (provider != null) {
            saveProviderToken(authentication, registrationId, user.getEmail(), provider, externalLogin);
        }

        UserPrincipal userPrincipal = UserPrincipal.create(user);
        Authentication jwtAuth = new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                userPrincipal, null, userPrincipal.getAuthorities());
        String jwt = tokenProvider.generateToken(jwtAuth);
        ResponseCookie cookie = tokenProvider.generateJwtCookie(jwt);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        log.info("OAuth login success for {} via {}", user.getEmail(), provider != null ? provider : registrationId);

        if (!AccessProvisioningService.STATUS_ACTIVE.equalsIgnoreCase(user.getStatus())) {
            String flag = AccessProvisioningService.STATUS_DENIED.equalsIgnoreCase(user.getStatus())
                    ? "denied"
                    : "pending";
            response.sendRedirect(frontendRedirect("/?access=" + flag));
            return;
        }

        if ("GITHUB".equals(provider)) {
            response.sendRedirect(frontendRedirect("/?github=connected"));
        } else if ("GITLAB".equals(provider)) {
            response.sendRedirect(frontendRedirect("/?gitlab=connected"));
        } else if ("JIRA".equals(provider)) {
            response.sendRedirect(frontendRedirect("/?jira=connected"));
        } else if ("MICROSOFT".equals(provider)) {
            response.sendRedirect(frontendRedirect("/?microsoft=success"));
        } else {
            response.sendRedirect(frontendRedirect("/?sso=success"));
        }
    }

    private String frontendRedirect(String path) {
        String base = frontendBaseUrl == null || frontendBaseUrl.isBlank()
                ? "http://localhost:5173"
                : frontendBaseUrl.trim();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (path == null || path.isBlank()) return base;
        return path.startsWith("/") ? base + path : base + "/" + path;
    }

    private User resolveExistingSessionUser(HttpServletRequest request) {
        try {
            String jwt = tokenProvider.extractJwtFromCookie(request);
            if (jwt == null || !tokenProvider.validateToken(jwt)) return null;
            String username = tokenProvider.getUsernameFromJwt(jwt);
            return userRepository.findByEmailIgnoreCase(username).orElse(null);
        } catch (Exception ex) {
            return null;
        }
    }

    private void saveProviderToken(Authentication authentication, String registrationId,
                                   String email, String provider, String externalLogin) {
        try {
            OAuth2AuthorizedClientService service = authorizedClientService.getIfAvailable();
            if (service == null || registrationId == null) {
                log.warn("No OAuth2AuthorizedClientService — cannot store {} token", provider);
                return;
            }
            OAuth2AuthorizedClient client = service.loadAuthorizedClient(registrationId, authentication.getName());
            if (client == null || client.getAccessToken() == null) {
                log.warn("{} OAuth succeeded but no access token for {}", provider, email);
                return;
            }
            String token = client.getAccessToken().getTokenValue();
            if (token == null || token.isBlank()) {
                log.warn("{} OAuth token empty for {}", provider, email);
                return;
            }
            Integration integration = integrationRepository
                    .findByUserEmailIgnoreCaseAndProviderIgnoreCase(email, provider)
                    .orElseGet(() -> Integration.builder()
                            .userEmail(email)
                            .provider(provider)
                            .build());
            integration.setStatus("CONNECTED");
            integration.setAccessToken(token);
            integration.setExternalLogin(externalLogin);
            integration.setDemoAccount(email);
            switch (provider) {
                case "GITHUB" -> {
                    integration.setDisplayName(externalLogin != null ? "GitHub @" + externalLogin : "GitHub (Connected)");
                    integration.setSiteUrl(externalLogin != null ? "https://github.com/" + externalLogin : "https://github.com");
                }
                case "GITLAB" -> {
                    String base = trimSlash(integrationProperties.getGitlab().getBaseUrl());
                    if (base.isBlank()) base = "https://gitlab.com";
                    integration.setDisplayName(externalLogin != null ? "GitLab @" + externalLogin : "GitLab (Connected)");
                    integration.setSiteUrl(externalLogin != null ? base + "/" + externalLogin : base);
                }
                case "JIRA" -> {
                    jiraClient.resolveCloudSite(token).ifPresentOrElse(site -> {
                        integration.setExternalId(site.cloudId());
                        integration.setSiteUrl(site.url() != null && !site.url().isBlank() ? site.url() : integrationProperties.getJira().getBaseUrl());
                        integration.setDisplayName("Jira · " + (site.name() != null ? site.name() : "Connected"));
                    }, () -> {
                        String site = integrationProperties.getJira().getBaseUrl();
                        integration.setDisplayName(externalLogin != null ? "Jira · " + externalLogin : "Jira (Connected)");
                        integration.setSiteUrl(site != null && !site.isBlank() ? site : "https://id.atlassian.com");
                    });
                }
                default -> {
                    integration.setDisplayName(provider + " (Connected)");
                }
            }
            Integration saved = integrationRepository.save(integration);
            log.info("Stored {} OAuth credentials for {} (token length {}, externalId={})",
                    provider, email, token.length(), saved.getExternalId());
        } catch (Exception ex) {
            log.warn("Failed to persist {} token for {}: {}", provider, email, ex.getMessage());
        }
    }

    private static String normalizeProvider(String registrationId) {
        if (registrationId == null) return null;
        return switch (registrationId.toLowerCase(Locale.ROOT)) {
            case "github" -> "GITHUB";
            case "gitlab" -> "GITLAB";
            case "jira" -> "JIRA";
            case "microsoft", "oidc" -> "MICROSOFT";
            default -> null;
        };
    }

    private static String nestedEmail(OAuth2User user) {
        Object emailObj = user.getAttributes().get("email");
        if (emailObj != null) return String.valueOf(emailObj);
        // GitLab sometimes nests under "public_email"
        Object pub = user.getAttributes().get("public_email");
        return pub == null ? null : String.valueOf(pub);
    }

    private static String stringAttr(OAuth2User user, String key) {
        Object v = user.getAttributes().get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String v : values) {
            if (v != null && !v.isBlank() && !"null".equalsIgnoreCase(v)) return v;
        }
        return null;
    }

    private static String trimSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
