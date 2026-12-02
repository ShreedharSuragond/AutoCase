package com.example.autocase.analytics;

import com.example.autocase.auth.UserPrincipal;
import com.example.autocase.automation.GeneratedArtifactRepository;
import com.example.autocase.automation.GitDeliveryRepository;
import com.example.autocase.automation.TestScenarioRepository;
import com.example.autocase.automation.ValidationRunRepository;
import com.example.autocase.common.ApiResponse;
import com.example.autocase.project.ProjectRepository;
import com.example.autocase.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

    private final TestScenarioRepository testScenarioRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final ValidationRunRepository validationRunRepository;
    private final GitDeliveryRepository gitDeliveryRepository;
    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserAnalyticsDto>> myAnalytics(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required"));
        }

        var userId = principal.getId();
        long scenarios = testScenarioRepository.countByGenerationRequestUserId(userId);
        long artifacts = generatedArtifactRepository.countByGenerationRequestUserId(userId);
        long validationPassed = validationRunRepository.countByGenerationRequestUserIdAndStatusIgnoreCase(userId, "PASSED");
        long validationFailed = validationRunRepository.countByGenerationRequestUserIdAndStatusIgnoreCase(userId, "FAILED");
        long pending = testScenarioRepository.countByGenerationRequestUserIdAndStatusIgnoreCase(userId, "DRAFT");
        long delivered = gitDeliveryRepository.countByGenerationRequestUserIdAndStatusIgnoreCase(userId, "DELIVERED");
        long projects = projectRepository.count();

        UserAnalyticsDto dto = UserAnalyticsDto.builder()
                .scenariosGenerated(scenarios)
                .codeFilesGenerated(artifacts)
                .validationPassed(validationPassed)
                .validationFailed(validationFailed)
                .executionPassed(0)
                .executionFailed(0)
                .executionSkipped(0)
                .executionNotRun(scenarios)
                .pendingReviews(pending)
                .projects(projects)
                .mergeRequestsDelivered(delivered)
                .estimatedMinutesSaved(delivered * 12L)
                .build();

        return ResponseEntity.ok(ApiResponse.ok(dto));
    }

    @GetMapping("/organization")
    @PreAuthorize("hasAuthority('ORGANIZATION_ANALYTICS_VIEW')")
    public ResponseEntity<ApiResponse<OrgAnalyticsDto>> orgAnalytics() {
        long totalUsers = userRepository.count();
        long activeUsers = userRepository.findAll().stream()
                .filter(u -> "ACTIVE".equalsIgnoreCase(u.getStatus()))
                .count();
        long scenarios = testScenarioRepository.count();
        long artifacts = generatedArtifactRepository.count();
        long validationPassed = validationRunRepository.countByStatusIgnoreCase("PASSED");
        long validationFailed = validationRunRepository.countByStatusIgnoreCase("FAILED");
        long delivered = gitDeliveryRepository.findAll().stream()
                .filter(d -> "DELIVERED".equalsIgnoreCase(d.getStatus()))
                .count();

        OrgAnalyticsDto dto = OrgAnalyticsDto.builder()
                .totalUsers(totalUsers)
                .activeUsers(activeUsers)
                .inactiveUsers(Math.max(0, totalUsers - activeUsers))
                .projects(projectRepository.count())
                .scenariosGenerated(scenarios)
                .codeFilesGenerated(artifacts)
                .validationPassed(validationPassed)
                .validationFailed(validationFailed)
                .executionNotRun(scenarios)
                .mergeRequestsDelivered(delivered)
                .estimatedMinutesSaved(delivered * 12L)
                .build();

        return ResponseEntity.ok(ApiResponse.ok(dto));
    }
}
