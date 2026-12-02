package com.example.autocase.analytics;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OrgAnalyticsDto {
    private long totalUsers;
    private long activeUsers;
    private long inactiveUsers;
    private long projects;
    private long scenariosGenerated;
    private long codeFilesGenerated;
    private long validationPassed;
    private long validationFailed;
    private long executionNotRun;
    private long mergeRequestsDelivered;
    private long estimatedMinutesSaved;
}
