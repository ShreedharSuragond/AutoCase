package com.example.autocase.notification;

import com.example.autocase.auth.UserPrincipal;
import com.example.autocase.common.ApiResponse;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notification-preferences")
@RequiredArgsConstructor
public class NotificationPreferenceController {

    private final NotificationPreferenceRepository repository;

    @GetMapping
    public ResponseEntity<ApiResponse<PreferenceDto>> get(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error("Authentication required"));
        }
        NotificationPreference pref = repository.findByUserEmailIgnoreCase(principal.getEmail())
                .orElseGet(() -> repository.save(NotificationPreference.builder()
                        .userEmail(principal.getEmail())
                        .build()));
        return ResponseEntity.ok(ApiResponse.ok(toDto(pref)));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<PreferenceDto>> update(
            @RequestBody PreferenceDto body,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error("Authentication required"));
        }
        NotificationPreference pref = repository.findByUserEmailIgnoreCase(principal.getEmail())
                .orElseGet(() -> NotificationPreference.builder().userEmail(principal.getEmail()).build());
        pref.setGenerationEvents(body.isGenerationEvents());
        pref.setValidationEvents(body.isValidationEvents());
        pref.setDeliveryEvents(body.isDeliveryEvents());
        pref.setReviewEvents(body.isReviewEvents());
        pref.setEmailEnabled(body.isEmailEnabled());
        return ResponseEntity.ok(ApiResponse.ok(toDto(repository.save(pref)), "Preferences saved"));
    }

    private PreferenceDto toDto(NotificationPreference p) {
        return PreferenceDto.builder()
                .generationEvents(p.isGenerationEvents())
                .validationEvents(p.isValidationEvents())
                .deliveryEvents(p.isDeliveryEvents())
                .reviewEvents(p.isReviewEvents())
                .emailEnabled(p.isEmailEnabled())
                .build();
    }

    @Data
    @Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class PreferenceDto {
        private boolean generationEvents;
        private boolean validationEvents;
        private boolean deliveryEvents;
        private boolean reviewEvents;
        private boolean emailEnabled;
    }
}
