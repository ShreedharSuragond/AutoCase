package com.example.autocase.automation;

import com.example.autocase.integration.IntegrationProperties;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class TestExecutionService {

    private final IntegrationProperties properties;
    private final GeneratedArtifactRepository generatedArtifactRepository;

    public ExecutionResult run(GenerationRequest request) {
        long start = System.currentTimeMillis();
        List<String> logs = new ArrayList<>();
        logs.add("[INFO] AutoCase validation runner starting for " + request.getJiraTicketId());

        List<GeneratedArtifact> artifacts = generatedArtifactRepository.findByGenerationRequestId(request.getId());
        boolean structureOk = !artifacts.isEmpty();
        boolean syntaxOk = true;
        boolean locatorOk = true;
        boolean bindingOk = true;

        for (GeneratedArtifact artifact : artifacts) {
            String content = artifact.getContent() != null ? artifact.getContent() : "";
            logs.add("[INFO] Checking " + artifact.getFilePath());
            if ("FEATURE".equalsIgnoreCase(artifact.getFileType())) {
                if (!content.toLowerCase().contains("feature:") || !content.toLowerCase().contains("scenario")) {
                    syntaxOk = false;
                    logs.add("[ERROR] Feature file missing Feature/Scenario keywords");
                } else {
                    logs.add("[INFO] Gherkin structure OK");
                }
            }
            if ("PAGE_OBJECT".equalsIgnoreCase(artifact.getFileType())
                    || "STEP_DEF".equalsIgnoreCase(artifact.getFileType())) {
                if (!content.contains("class ") && !content.contains("public class")) {
                    locatorOk = false;
                    logs.add("[WARN] Java artifact may be incomplete: " + artifact.getFilePath());
                } else {
                    logs.add("[INFO] Java class structure OK");
                }
                if ("STEP_DEF".equalsIgnoreCase(artifact.getFileType())
                        && !(content.contains("@Given") || content.contains("@When") || content.contains("@Then"))) {
                    bindingOk = false;
                    logs.add("[WARN] Step definition annotations not found");
                }
            }
        }

        String executionStatus = "NOT_RUN";
        if (properties.getRunner().isEnabled() && properties.getRunner().hasExternalCommand()) {
            try {
                Path workDir = Files.createTempDirectory("autocase-runner-");
                for (GeneratedArtifact artifact : artifacts) {
                    Path file = workDir.resolve(artifact.getFilePath());
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, artifact.getContent() != null ? artifact.getContent() : "", StandardCharsets.UTF_8);
                }
                logs.add("[INFO] Artifacts written to " + workDir);
                ProcessBuilder pb = new ProcessBuilder("bash", "-lc", properties.getRunner().getCommand());
                pb.directory(workDir.toFile());
                pb.redirectErrorStream(true);
                Process process = pb.start();
                boolean finished = process.waitFor(properties.getRunner().getTimeoutSeconds(), TimeUnit.SECONDS);
                String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                logs.add(output);
                if (!finished) {
                    process.destroyForcibly();
                    executionStatus = "FAILED";
                    logs.add("[ERROR] Runner timed out");
                } else if (process.exitValue() == 0) {
                    executionStatus = "PASSED";
                    logs.add("[INFO] External runner PASSED");
                } else {
                    executionStatus = "FAILED";
                    logs.add("[ERROR] External runner exit code " + process.exitValue());
                }
            } catch (IOException | InterruptedException ex) {
                Thread.currentThread().interrupt();
                executionStatus = "FAILED";
                logs.add("[ERROR] Runner exception: " + ex.getMessage());
            }
        } else {
            logs.add("[INFO] Tests not run – set autocase.integrations.runner.command to execute (e.g. mvn -q test)");
        }

        boolean passed = structureOk && syntaxOk && locatorOk && bindingOk && !"FAILED".equals(executionStatus);
        return ExecutionResult.builder()
                .status(passed ? "PASSED" : "FAILED")
                .structurePassed(structureOk)
                .syntaxPassed(syntaxOk)
                .locatorChecksPassed(locatorOk)
                .stepBindingPassed(bindingOk)
                .executionStatus(executionStatus)
                .logs(String.join("\n", logs))
                .executionTimeMs(System.currentTimeMillis() - start)
                .build();
    }

    @Data
    @Builder
    public static class ExecutionResult {
        private String status;
        private boolean structurePassed;
        private boolean syntaxPassed;
        private boolean locatorChecksPassed;
        private boolean stepBindingPassed;
        private String executionStatus;
        private String logs;
        private long executionTimeMs;
    }
}
