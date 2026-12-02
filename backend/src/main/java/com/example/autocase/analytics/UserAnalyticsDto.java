package com.example.autocase.analytics;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class UserAnalyticsDto {
    /** AI created a scenario (blueprint: Generated). */
    private long scenariosGenerated;
    /** Automation files created. */
    private long codeFilesGenerated;
    /** Technical validation checks succeeded. */
    private long validationPassed;
    private long validationFailed;
    /** Actual test run outcomes — kept separate from validation. */
    private long executionPassed;
    private long executionFailed;
    private long executionSkipped;
    private long executionNotRun;
    private long pendingReviews;
    private long projects;
    private long mergeRequestsDelivered;
    private long estimatedMinutesSaved;
}
