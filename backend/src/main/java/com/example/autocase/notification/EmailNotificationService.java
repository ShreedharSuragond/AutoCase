package com.example.autocase.notification;

import com.example.autocase.integration.IntegrationProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationService {

    private final IntegrationProperties properties;
    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    public boolean isLive() {
        return properties.getMail().isLive() && mailSenderProvider.getIfAvailable() != null;
    }

    public boolean isDevCodeRevealEnabled() {
        return properties.getMail().isRevealDevCode();
    }

    public void sendIfEnabled(String to, String subject, String body) {
        send(to, subject, body);
    }

    /** @return true if the message was handed to SMTP successfully */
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
        if (!properties.getMail().isLive()) {
            log.warn(
                    "Email skipped — mail not ready (enabled={}, host={}, username set={}, password set={})",
                    properties.getMail().isEnabled(),
                    properties.getMail().getHost(),
                    properties.getMail().getUsername() != null && !properties.getMail().getUsername().isBlank(),
                    properties.getMail().getPassword() != null && !properties.getMail().getPassword().isBlank()
            );
            return false;
        }
        try {
            JavaMailSender sender = mailSenderProvider.getIfAvailable();
            if (sender == null) {
                log.warn("Email skipped — JavaMailSender bean not available (check spring.mail.*)");
                return false;
            }
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(properties.getMail().getFrom());
            message.setTo(to);
            message.setSubject(subject);
            message.setText(body);
            sender.send(message);
            log.info("Email sent to {}", to);
            return true;
        } catch (Exception ex) {
            log.warn("Email send failed: {}", ex.getMessage());
            return false;
        }
    }
}
