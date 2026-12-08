package com.example.autocase.notification;

import com.example.autocase.integration.IntegrationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationService {

    private final IntegrationProperties properties;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(12))
            .build();

    public boolean isLive() {
        IntegrationProperties.Mail mail = properties.getMail();
        if (mail.isHttpLive()) {
            return true;
        }
        return mail.isSmtpLive() && mailSenderProvider.getIfAvailable() != null;
    }

    public boolean isDevCodeRevealEnabled() {
        return properties.getMail().isRevealDevCode();
    }

    public void sendIfEnabled(String to, String subject, String body) {
        send(to, subject, body);
    }

    /** @return true if the message was handed to the mail provider successfully */
    public boolean sendVerificationCode(String to, String code) {
        String subject = "Your AutoCase verification code";
        String body = """
                Your AutoCase verification code is: %s

                This code expires in 10 minutes.
                If you did not request this, you can ignore this email.
                """.formatted(code);
        return send(to, subject, body);
    }

    private boolean send(String to, String subject, String body) {
        IntegrationProperties.Mail mail = properties.getMail();
        if (!mail.isLive()) {
            log.warn(
                    "Email skipped — mail not ready (enabled={}, httpProvider={}, httpKeySet={}, host={}, username set={})",
                    mail.isEnabled(),
                    mail.getHttpProvider(),
                    mail.getHttpApiKey() != null && !mail.getHttpApiKey().isBlank(),
                    mail.getHost(),
                    mail.getUsername() != null && !mail.getUsername().isBlank()
            );
            return false;
        }

        // Prefer HTTPS APIs on cloud hosts (Render blocks outbound SMTP).
        if (mail.isHttpLive()) {
            try {
                if (sendViaHttp(to, subject, body)) {
                    log.info("Email sent via {} HTTP API to {}", mail.getHttpProvider(), to);
                    return true;
                }
            } catch (Exception ex) {
                log.warn("HTTP email send failed ({}): {}", mail.getHttpProvider(), ex.getMessage());
            }
        }

        if (!mail.isSmtpLive()) {
            return false;
        }

        try {
            JavaMailSender sender = mailSenderProvider.getIfAvailable();
            if (sender == null) {
                log.warn("Email skipped — JavaMailSender bean not available (check spring.mail.*)");
                return false;
            }
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(mail.getFrom());
            message.setTo(to);
            message.setSubject(subject);
            message.setText(body);
            sender.send(message);
            log.info("Email sent via SMTP to {}", to);
            return true;
        } catch (Exception ex) {
            log.warn("Email send failed: {}", ex.getMessage());
            return false;
        }
    }

    private boolean sendViaHttp(String to, String subject, String body) throws Exception {
        String provider = properties.getMail().getHttpProvider().trim().toLowerCase(Locale.ROOT);
        return switch (provider) {
            case "brevo", "sendinblue" -> sendViaBrevo(to, subject, body);
            case "resend" -> sendViaResend(to, subject, body);
            default -> throw new IllegalArgumentException("Unsupported mail http provider: " + provider);
        };
    }

    private boolean sendViaBrevo(String to, String subject, String body) throws Exception {
        IntegrationProperties.Mail mail = properties.getMail();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sender", Map.of("email", mail.getFrom(), "name", "AutoCase"));
        payload.put("to", List.of(Map.of("email", to)));
        payload.put("subject", subject);
        payload.put("textContent", body);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.brevo.com/v3/smtp/email"))
                .timeout(Duration.ofSeconds(20))
                .header("accept", "application/json")
                .header("content-type", "application/json")
                .header("api-key", mail.getHttpApiKey().trim())
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return true;
        }
        log.warn("Brevo HTTP {} — {}", response.statusCode(), truncate(response.body()));
        return false;
    }

    private boolean sendViaResend(String to, String subject, String body) throws Exception {
        IntegrationProperties.Mail mail = properties.getMail();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("from", mail.getFrom());
        payload.put("to", List.of(to));
        payload.put("subject", subject);
        payload.put("text", body);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.resend.com/emails"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + mail.getHttpApiKey().trim())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 200 && response.statusCode() < 300) {
            return true;
        }
        log.warn("Resend HTTP {} — {}", response.statusCode(), truncate(response.body()));
        return false;
    }

    private static String truncate(String body) {
        if (body == null) return "";
        return body.length() > 300 ? body.substring(0, 300) + "…" : body;
    }
}
