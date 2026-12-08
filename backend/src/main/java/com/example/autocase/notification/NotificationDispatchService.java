package com.example.autocase.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDispatchService {

    public enum Channel {
        GENERATION,
        VALIDATION,
        DELIVERY,
        REVIEW,
        SYSTEM
    }

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final EmailNotificationService emailNotificationService;

    @Transactional
    public void notifyUser(
            String email,
            Channel channel,
            String title,
            String message,
            String type,
            String link,
            String emailSubject
    ) {
        if (email == null || email.isBlank()) {
            return;
        }

        NotificationPreference prefs = preferenceRepository.findByUserEmailIgnoreCase(email)
                .orElse(null);

        boolean allowInApp = prefs == null || allowsInApp(prefs, channel);
        boolean allowEmail = prefs != null && prefs.isEmailEnabled() && allowsInApp(prefs, channel);

        // SYSTEM (access approve/deny, admin alerts) always creates in-app; email only if enabled.
        if (channel == Channel.SYSTEM) {
            allowInApp = true;
            allowEmail = prefs == null || prefs.isEmailEnabled();
        }

        if (allowInApp) {
            notificationRepository.save(Notification.builder()
                    .userEmail(email)
                    .title(title)
                    .message(message)
                    .type(type != null ? type : "INFO")
                    .link(link)
                    .isRead(false)
                    .build());
        }

        if (allowEmail && emailSubject != null && !emailSubject.isBlank()) {
            emailNotificationService.sendIfEnabled(email, emailSubject, message);
        } else if (!allowEmail) {
            log.debug("Email skipped for {} (prefs emailEnabled=false or channel off)", email);
        }
    }

    private static boolean allowsInApp(NotificationPreference prefs, Channel channel) {
        return switch (channel) {
            case GENERATION -> prefs.isGenerationEvents();
            case VALIDATION -> prefs.isValidationEvents();
            case DELIVERY -> prefs.isDeliveryEvents();
            case REVIEW -> prefs.isReviewEvents();
            case SYSTEM -> true;
        };
    }
}
