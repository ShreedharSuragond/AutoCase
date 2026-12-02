package com.example.autocase.automation;

import com.example.autocase.audit.AuditEvent;
import com.example.autocase.audit.AuditEventRepository;
import com.example.autocase.common.ApiResponse;
import com.example.autocase.notification.Notification;
import com.example.autocase.notification.NotificationRepository;
import com.example.autocase.auth.UserPrincipal;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AutomationController {

    private final AutomationService automationService;
    private final GenerationPipelineService generationPipelineService;
    private final GenerationRequestRepository generationRequestRepository;
    private final NotificationRepository notificationRepository;
    private final AuditEventRepository auditEventRepository;
    private final UserRepository userRepository;

    @GetMapping("/generations/latest")
    public ResponseEntity<ApiResponse<GenerationRequest>> getLatestGeneration() {
        List<GenerationRequest> list = generationRequestRepository.findTop5ByOrderByCreatedAtDesc();
        if (list.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.ok(null, "No requests found"));
        }
        return ResponseEntity.ok(ApiResponse.ok(list.get(0)));
    }

    /** Blueprint: POST /api/generations */
    @PostMapping("/generations")
    public ResponseEntity<ApiResponse<GenerationDetailDto>> createGeneration(
            @Valid @RequestBody CreateGenerationRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) {
            return unauthorized();
        }
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(ApiResponse.ok(generationPipelineService.create(request, user), "Generation created"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    @GetMapping("/generations/{id}")
    public ResponseEntity<ApiResponse<GenerationDetailDto>> getGeneration(@PathVariable UUID id) {
        try {
            return ResponseEntity.ok(ApiResponse.ok(generationPipelineService.get(id)));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/generations/{id}/analyze")
    public ResponseEntity<ApiResponse<GenerationDetailDto>> analyze(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) return unauthorized();
        try {
            return ResponseEntity.ok(ApiResponse.ok(generationPipelineService.analyze(id, user), "Analysis complete"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @GetMapping("/generations/{id}/scenarios")
    public ResponseEntity<ApiResponse<List<GenerationDetailDto.ScenarioDto>>> getScenarios(@PathVariable UUID id) {
        try {
            return ResponseEntity.ok(ApiResponse.ok(generationPipelineService.listScenarios(id)));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @GetMapping("/generations")
    public ResponseEntity<ApiResponse<List<GenerationDetailDto>>> listGenerations(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) return unauthorized();
        boolean isAdmin = principal.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ORGANIZATION_ANALYTICS_VIEW")
                        || a.getAuthority().equals("ROLE_SUPER_ADMIN")
                        || a.getAuthority().equals("ROLE_ADMIN"));
        List<GenerationDetailDto> list = isAdmin
                ? generationPipelineService.listAll()
                : generationPipelineService.listForUser(user);
        return ResponseEntity.ok(ApiResponse.ok(list));
    }

    @PutMapping("/generations/{id}/scenarios")
    public ResponseEntity<ApiResponse<GenerationDetailDto>> approveScenarios(
            @PathVariable UUID id,
            @RequestBody(required = false) UpdateScenariosRequest body,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) return unauthorized();
        try {
            return ResponseEntity.ok(ApiResponse.ok(
                    generationPipelineService.approveScenarios(id, user, body),
                    "Scenarios approved"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/generations/{id}/generate-code")
    public ResponseEntity<ApiResponse<GenerationDetailDto>> generateCode(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) return unauthorized();
        try {
            return ResponseEntity.ok(ApiResponse.ok(generationPipelineService.generateCode(id, user), "Code generated"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @GetMapping("/generations/{id}/artifacts")
    public ResponseEntity<ApiResponse<List<GenerationDetailDto.ArtifactDto>>> getArtifacts(@PathVariable UUID id) {
        try {
            return ResponseEntity.ok(ApiResponse.ok(generationPipelineService.listArtifacts(id)));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/generations/{id}/validate")
    public ResponseEntity<ApiResponse<GenerationDetailDto>> validate(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) return unauthorized();
        try {
            return ResponseEntity.ok(ApiResponse.ok(generationPipelineService.validate(id, user), "Validation complete"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/generations/{id}/deliver")
    public ResponseEntity<ApiResponse<GenerationDetailDto>> deliver(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) return unauthorized();
        try {
            return ResponseEntity.ok(ApiResponse.ok(generationPipelineService.deliver(id, user), "Delivered to GitLab"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(ex.getMessage()));
        }
    }

    /** Legacy demo shortcut — still used by older UI; prefer staged pipeline. */
    @PostMapping("/generations/demo-seed")
    public ResponseEntity<ApiResponse<GenerationRequest>> seedDemo(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        User user = requireUser(principal);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required"));
        }

        GenerationRequest request = automationService.createProviderSearchDemo(user);
        return ResponseEntity.ok(ApiResponse.ok(request, "Provider Search Demo workflow created"));
    }

    @GetMapping("/notifications")
    public ResponseEntity<ApiResponse<List<Notification>>> getNotifications(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required"));
        }
        List<Notification> notifications =
                notificationRepository.findAllByUserEmailOrderByCreatedAtDesc(principal.getEmail());
        return ResponseEntity.ok(ApiResponse.ok(notifications));
    }

    @PatchMapping("/notifications/{id}/read")
    public ResponseEntity<ApiResponse<Void>> markNotificationRead(
            @PathVariable UUID id,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required"));
        }

        return notificationRepository.findById(id)
                .filter(n -> n.getUserEmail().equalsIgnoreCase(principal.getEmail()))
                .map(n -> {
                    n.setRead(true);
                    notificationRepository.save(n);
                    return ResponseEntity.ok(ApiResponse.<Void>ok(null, "Marked as read"));
                })
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error("Notification not found")));
    }

    @GetMapping("/admin/audit-logs")
    @PreAuthorize("hasAuthority('AUDIT_VIEW')")
    public ResponseEntity<ApiResponse<List<AuditEvent>>> getAuditLogs() {
        List<AuditEvent> logs = auditEventRepository.findTop100ByOrderByCreatedAtDesc();
        return ResponseEntity.ok(ApiResponse.ok(logs));
    }

    private User requireUser(UserPrincipal principal) {
        if (principal == null) return null;
        return userRepository.findById(principal.getId()).orElse(null);
    }

    private <T> ResponseEntity<ApiResponse<T>> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error("Authentication required"));
    }
}
