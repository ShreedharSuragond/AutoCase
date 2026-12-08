package com.example.autocase.integration;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "autocase.integrations")
public class IntegrationProperties {

    private final Jira jira = new Jira();
    private final Gitlab gitlab = new Gitlab();
    private final Github github = new Github();
    private final Mail mail = new Mail();
    private final Sso sso = new Sso();
    private final Runner runner = new Runner();

    @Data
    public static class Jira {
        private boolean enabled = false;
        private String baseUrl = "";
        private String email = "";
        private String apiToken = "";
        /** Atlassian OAuth 2.0 (3LO) app — Connect → Jira login */
        private String oauthClientId = "";
        private String oauthClientSecret = "";

        public boolean isLive() {
            return enabled
                    && baseUrl != null && !baseUrl.isBlank()
                    && email != null && !email.isBlank()
                    && apiToken != null && !apiToken.isBlank();
        }

        public boolean isOauthLive() {
            return oauthClientId != null && !oauthClientId.isBlank()
                    && oauthClientSecret != null && !oauthClientSecret.isBlank();
        }
    }

    @Data
    public static class Gitlab {
        private boolean enabled = false;
        private String baseUrl = "https://gitlab.com";
        private String token = "";
        private String projectId = "";
        private String defaultBranch = "main";
        /** Shared secret for X-Gitlab-Token on /api/webhooks/gitlab */
        private String webhookSecret = "";
        /** GitLab OAuth app — Connect → GitLab login */
        private String oauthClientId = "";
        private String oauthClientSecret = "";

        public boolean isLive() {
            return enabled
                    && token != null && !token.isBlank()
                    && projectId != null && !projectId.isBlank();
        }

        public boolean isOauthLive() {
            return oauthClientId != null && !oauthClientId.isBlank()
                    && oauthClientSecret != null && !oauthClientSecret.isBlank();
        }
    }

    @Data
    public static class Github {
        private boolean enabled = false;
        private String apiUrl = "https://api.github.com";
        private String token = "";
        /** owner/repo used for live delivery when project override is absent */
        private String repository = "";
        private String defaultBranch = "main";
        /** Shared secret for X-Hub-Signature-256 on /api/webhooks/github */
        private String webhookSecret = "";
        /** OAuth App client for “Login with GitHub” / import repos */
        private String oauthClientId = "";
        private String oauthClientSecret = "";

        public boolean isLive() {
            return enabled
                    && token != null && !token.isBlank()
                    && repository != null && !repository.isBlank();
        }

        public boolean isOauthLive() {
            return oauthClientId != null && !oauthClientId.isBlank()
                    && oauthClientSecret != null && !oauthClientSecret.isBlank();
        }
    }

    @Data
    public static class Mail {
        private boolean enabled = false;
        private String from = "noreply@autocase.ai";
        /** Legacy flag — OTP codes are never returned in API responses. */
        private boolean revealDevCode = false;
        /** Bound from spring.mail.* so we can validate readiness. */
        private String host = "";
        private String username = "";
        private String password = "";
        /**
         * Cloud-safe transactional email over HTTPS (preferred on Render/free PaaS where SMTP is blocked).
         * Values: brevo | resend | (blank = SMTP only)
         */
        private String httpProvider = "";
        /** Brevo API key (xkeysib-...) or Resend key (re_...). Not the SMTP key. */
        private String httpApiKey = "";

        public boolean isHttpLive() {
            return enabled
                    && httpApiKey != null && !httpApiKey.isBlank()
                    && httpProvider != null && !httpProvider.isBlank();
        }

        public boolean isSmtpLive() {
            if (!enabled || host == null || host.isBlank()) {
                return false;
            }
            // Local catchers (Mailpit/MailHog) accept unauthenticated SMTP.
            if (isLocalSmtpHost(host)) {
                return true;
            }
            return username != null && !username.isBlank()
                    && password != null && !password.isBlank();
        }

        public boolean isLive() {
            return isHttpLive() || isSmtpLive();
        }

        private static boolean isLocalSmtpHost(String host) {
            String h = host.trim().toLowerCase();
            return "localhost".equals(h)
                    || "127.0.0.1".equals(h)
                    || "::1".equals(h)
                    || "mailpit".equals(h)
                    || "mailhog".equals(h);
        }
    }

    @Data
    public static class Sso {
        private boolean enabled = false;
        private String providerName = "Microsoft";
        /** Azure AD / Entra app (Microsoft login) */
        private String clientId = "";
        private String clientSecret = "";
        /** common | organizations | consumers | or tenant GUID */
        private String tenantId = "common";
        /** Optional full issuer override (e.g. https://login.microsoftonline.com/{tenant}/v2.0) */
        private String issuerUri = "";

        public boolean isLive() {
            return enabled
                    && clientId != null && !clientId.isBlank()
                    && clientSecret != null && !clientSecret.isBlank();
        }
    }

    @Data
    public static class Runner {
        /** If true, attempt local syntax/structure execution checks beyond stub. */
        private boolean enabled = true;
        /** Optional shell command, e.g. mvn -q -DskipTests compile */
        private String command = "";
        private int timeoutSeconds = 120;

        public boolean hasExternalCommand() {
            return command != null && !command.isBlank();
        }
    }
}
