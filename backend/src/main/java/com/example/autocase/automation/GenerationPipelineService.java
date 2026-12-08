package com.example.autocase.automation;

import com.example.autocase.ai.AiAnalysisResult;
import com.example.autocase.ai.AiGenerationService;
import com.example.autocase.audit.AuditEvent;
import com.example.autocase.audit.AuditEventRepository;
import com.example.autocase.integration.GitHubClient;
import com.example.autocase.integration.GitLabClient;
import com.example.autocase.integration.Integration;
import com.example.autocase.integration.IntegrationRepository;
import com.example.autocase.integration.SourceCommitAnalyzer;
import com.example.autocase.notification.NotificationDispatchService;
import com.example.autocase.project.Project;
import com.example.autocase.project.ProjectRepository;
import com.example.autocase.user.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Blueprint-aligned generation pipeline.
 * Stages: Draft → Analyzing → Scenarios Ready → Code Generated → Validating → Delivered
 * Uses live AI when configured; otherwise contextual stub generation.
 */
@Service
@RequiredArgsConstructor
public class GenerationPipelineService {

    private final ProjectRepository projectRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final TestScenarioRepository testScenarioRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final ValidationRunRepository validationRunRepository;
    private final GitDeliveryRepository gitDeliveryRepository;
    private final AuditEventRepository auditEventRepository;
    private final AiGenerationService aiGenerationService;
    private final GitLabClient gitLabClient;
    private final GitHubClient gitHubClient;
    private final SourceCommitAnalyzer sourceCommitAnalyzer;
    private final TestExecutionService testExecutionService;
    private final NotificationDispatchService notificationDispatchService;
    private final IntegrationRepository integrationRepository;

    @Transactional
    public GenerationDetailDto create(CreateGenerationRequest input, User user) {
        Project project = resolveProject(input, user);

        String ticket = input.getJiraTicketId() != null && !input.getJiraTicketId().isBlank()
                ? input.getJiraTicketId().trim().toUpperCase()
                : (input.getGitlabIssueId() != null && !input.getGitlabIssueId().isBlank()
                ? "GL-" + input.getGitlabIssueId().replace("#", "").trim()
                : "REQ-" + System.currentTimeMillis() % 100000);

        String sourcesLabel = (input.getSources() == null || input.getSources().isEmpty())
                ? "manual"
                : String.join(" + ", input.getSources());

        String framework = input.getFrameworkOverride() != null && !input.getFrameworkOverride().isBlank()
                ? input.getFrameworkOverride().trim()
                : project.getFramework();

        String title = input.getTitle() != null && !input.getTitle().isBlank()
                ? input.getTitle().trim()
                : "Automation for " + ticket;

        StringBuilder requirement = new StringBuilder();
        if (input.getManualRequirement() != null && !input.getManualRequirement().isBlank()) {
            requirement.append(input.getManualRequirement().trim()).append("\n\n");
        }
        if (input.getVideoNotes() != null && !input.getVideoNotes().isBlank()) {
            requirement.append("Video / recording observations:\n").append(input.getVideoNotes().trim()).append("\n\n");
        }
        if (input.getExistingTestsText() != null && !input.getExistingTestsText().isBlank()) {
            requirement.append("Existing test cases reference:\n").append(input.getExistingTestsText().trim()).append("\n\n");
        }
        if (input.getApiSpecText() != null && !input.getApiSpecText().isBlank()) {
            requirement.append("API documentation / OpenAPI notes:\n").append(input.getApiSpecText().trim()).append("\n\n");
        }
        if (input.getAttachments() != null && !input.getAttachments().isEmpty()) {
            requirement.append("Attached references: ").append(String.join(", ", input.getAttachments())).append("\n");
        }

        SourceCommitAnalyzer.CommitAnalysis commitAnalysis = null;
        boolean analyzeCommit = Boolean.TRUE.equals(input.getAnalyzeSourceCommit())
                || (input.getSourceCommitSha() != null && !input.getSourceCommitSha().isBlank())
                || (input.getTriggerType() != null && input.getTriggerType().toUpperCase().startsWith("COMMIT"));
        if (analyzeCommit && project.resolveSourceRepoUrl() != null) {
            commitAnalysis = sourceCommitAnalyzer.analyzeForGeneration(project, input.getSourceCommitSha());
            requirement.append(commitAnalysis.getRequirementText()).append("\n");
            if (!sourcesLabel.contains("commit")) {
                sourcesLabel = sourcesLabel + " + source-commit";
            }
            if (title.startsWith("Automation for")) {
                title = "Tests for commit " + commitAnalysis.getSha().substring(0, Math.min(8, commitAnalysis.getSha().length()));
            }
            if (ticket.startsWith("REQ-")) {
                ticket = "SHA-" + commitAnalysis.getSha().substring(0, Math.min(8, commitAnalysis.getSha().length())).toUpperCase();
            }
        }

        requirement.append("Source application repo (A): ")
                .append(project.resolveSourceRepoUrl() != null ? project.resolveSourceRepoUrl() : "(not configured)")
                .append("\n");
        requirement.append("Automation repo (B / MR target): ").append(project.resolveAutomationRepoUrl()).append("\n");
        requirement.append("Target framework/language: ").append(framework).append("\n");
        requirement.append("Instruction sources: ").append(sourcesLabel).append("\n");

        String targetFolder = project.resolveAutomationFolder() != null && !project.resolveAutomationFolder().isBlank()
                ? project.resolveAutomationFolder()
                : inferTargetFolder(framework);
        String trigger = input.getTriggerType() != null && !input.getTriggerType().isBlank()
                ? input.getTriggerType().trim().toUpperCase()
                : (commitAnalysis != null ? "COMMIT_MANUAL" : "MANUAL");

        GenerationRequest request = GenerationRequest.builder()
                .project(project)
                .user(user)
                .jiraTicketId(ticket)
                .gitlabIssueId(input.getGitlabIssueId())
                .title(title)
                .instructionType(input.getInstructionType() != null && !input.getInstructionType().isBlank()
                        ? input.getInstructionType()
                        : sourcesLabel)
                .status("DRAFT")
                .targetRepo(project.resolveAutomationRepoUrl())
                .targetBranch(project.resolveAutomationBranch())
                .targetFolder(targetFolder)
                .sourceRepo(project.resolveSourceRepoUrl())
                .sourceCommitSha(commitAnalysis != null ? commitAnalysis.getSha() : null)
                .sourceCommitMessage(commitAnalysis != null ? commitAnalysis.getMessage() : null)
                .triggerType(trigger)
                .requirementSummary(requirement.toString().trim())
                .observations(commitAnalysis != null ? commitAnalysis.getObservations() : null)
                .build();

        GenerationRequest saved = generationRequestRepository.save(request);
        audit(user.getEmail(), "GENERATION_CREATED", saved.getId(),
                "Generation draft created for " + ticket + " sources=[" + sourcesLabel + "] framework=" + framework
                        + " A→B trigger=" + trigger);
        return toDetail(saved);
    }

    /** Webhook / system path: create draft from a push on source repo A. */
    @Transactional
    public GenerationDetailDto createFromSourceCommit(Project project, User user, String commitSha, String triggerType) {
        CreateGenerationRequest input = new CreateGenerationRequest();
        input.setProjectId(project.getId());
        input.setProjectKey(project.getProjectKey());
        input.setAnalyzeSourceCommit(true);
        input.setSourceCommitSha(commitSha);
        input.setTriggerType(triggerType != null ? triggerType : "COMMIT_WEBHOOK");
        input.setSources(List.of("source-commit"));
        input.setInstructionType("Source commit → automation repo");
        input.setTitle(null);
        return create(input, user);
    }

    private String inferTargetFolder(String framework) {
        if (framework == null) return "src/test";
        String f = framework.toLowerCase();
        if (f.contains("playwright") && (f.contains("typescript") || f.contains("javascript") || f.contains("ts"))) {
            return "tests";
        }
        if (f.contains("pytest") || f.contains("python")) {
            return "tests";
        }
        if (f.contains("cucumber") || f.contains("selenium") || f.contains("java")) {
            return "src/test/java";
        }
        return "src/test";
    }

    private String inferLanguage(String framework) {
        if (framework == null) return "Java";
        String f = framework.toLowerCase();
        if (f.contains("typescript") || f.contains("playwright") && f.contains("ts")) return "TypeScript";
        if (f.contains("javascript")) return "JavaScript";
        if (f.contains("python") || f.contains("pytest")) return "Python";
        if (f.contains("java")) return "Java";
        return framework;
    }

    private String inferBuildTool(String framework) {
        if (framework == null) return "Maven";
        String f = framework.toLowerCase();
        if (f.contains("gradle")) return "Gradle";
        if (f.contains("playwright") || f.contains("typescript") || f.contains("javascript")) return "npm / Playwright";
        if (f.contains("pytest") || f.contains("python")) return "pytest / pip";
        if (f.contains("maven")) return "Maven";
        return "Maven";
    }

    @Transactional(readOnly = true)
    public GenerationDetailDto get(UUID id) {
        GenerationRequest request = requireRequest(id);
        return toDetail(request);
    }

    @Transactional
    public GenerationDetailDto analyze(UUID id, User user) {
        GenerationRequest request = requireRequest(id);
        request.setStatus("ANALYZING");

        Project project = request.getProject();
        AiAnalysisResult ai = aiGenerationService.analyzeAndGenerate(
                request.getJiraTicketId(),
                request.getTitle(),
                request.getRequirementSummary(),
                project != null ? project.getFramework() : "Java + Selenium + Cucumber + POM"
        );

        if (ai.getTitle() != null && !ai.getTitle().isBlank()) {
            request.setTitle(ai.getTitle());
        }
        request.setRequirementSummary(ai.getRequirementSummary());
        request.setObservations(ai.getObservations() + " [AI mode: " + ai.getMode() + "]");
        request.setAssumptions(ai.getAssumptions());
        request.setStatus("SCENARIOS_READY");

        List<TestScenario> existing = testScenarioRepository.findByGenerationRequestIdOrderByOrderIndexAsc(id);
        if (existing.isEmpty() && ai.getScenarios() != null && !ai.getScenarios().isEmpty()) {
            AtomicInteger order = new AtomicInteger(1);
            List<TestScenario> scenarios = new ArrayList<>();
            for (AiAnalysisResult.AiScenario s : ai.getScenarios()) {
                scenarios.add(TestScenario.builder()
                        .generationRequest(request)
                        .title((s.getCode() != null ? s.getCode() + ": " : "") + s.getTitle())
                        .scenarioType(s.getScenarioType() != null ? s.getScenarioType() : "Functional")
                        .description(s.getDescription())
                        .bddGherkin(s.getBddGherkin())
                        .status("DRAFT")
                        .orderIndex(order.getAndIncrement())
                        .build());
            }
            testScenarioRepository.saveAll(scenarios);
        } else if (existing.isEmpty()) {
            seedBlueprintScenarios(request);
        }

        // Cache generated artifacts for later generate-code step if AI already produced them
        if (generatedArtifactRepository.findByGenerationRequestId(id).isEmpty()
                && ai.getArtifacts() != null && !ai.getArtifacts().isEmpty()) {
            List<GeneratedArtifact> artifacts = new ArrayList<>();
            for (AiAnalysisResult.AiArtifact a : ai.getArtifacts()) {
                artifacts.add(GeneratedArtifact.builder()
                        .generationRequest(request)
                        .filePath(a.getFilePath())
                        .fileType(a.getFileType())
                        .language(a.getLanguage())
                        .content(a.getContent())
                        .build());
            }
            generatedArtifactRepository.saveAll(artifacts);
        }

        generationRequestRepository.save(request);
        audit(user.getEmail(), "REQUIREMENT_ANALYSIS", id,
                "Requirement analysis completed for " + request.getJiraTicketId() + " via " + ai.getMode());
        return toDetail(request);
    }

    @Transactional(readOnly = true)
    public List<GenerationDetailDto.ScenarioDto> listScenarios(UUID id) {
        requireRequest(id);
        return testScenarioRepository.findByGenerationRequestIdOrderByOrderIndexAsc(id).stream()
                .map(this::toScenarioDto)
                .toList();
    }

    @Transactional
    public GenerationDetailDto approveScenarios(UUID id, User user) {
        return approveScenarios(id, user, null);
    }

    @Transactional
    public GenerationDetailDto approveScenarios(UUID id, User user, UpdateScenariosRequest updates) {
        GenerationRequest request = requireRequest(id);
        List<TestScenario> scenarios = testScenarioRepository.findByGenerationRequestIdOrderByOrderIndexAsc(id);

        if (updates != null && updates.getScenarios() != null) {
            for (UpdateScenariosRequest.ScenarioUpdate update : updates.getScenarios()) {
                if (update.getId() == null) continue;
                scenarios.stream()
                        .filter(s -> s.getId().equals(update.getId()))
                        .findFirst()
                        .ifPresent(s -> {
                            if (update.getTitle() != null && !update.getTitle().isBlank()) {
                                s.setTitle(update.getTitle().trim());
                            }
                            if (update.getScenarioType() != null && !update.getScenarioType().isBlank()) {
                                s.setScenarioType(update.getScenarioType().trim());
                            }
                            if (update.getDescription() != null) {
                                s.setDescription(update.getDescription());
                            }
                            if (Boolean.FALSE.equals(update.getSelected())) {
                                s.setStatus("REJECTED");
                            } else if (update.getStatus() != null && !update.getStatus().isBlank()) {
                                s.setStatus(update.getStatus().trim().toUpperCase());
                            } else {
                                s.setStatus("APPROVED");
                            }
                        });
            }
        } else {
            for (TestScenario scenario : scenarios) {
                if (!"REJECTED".equalsIgnoreCase(scenario.getStatus())) {
                    scenario.setStatus("APPROVED");
                }
            }
        }

        testScenarioRepository.saveAll(scenarios);
        request.setStatus("APPROVED");
        generationRequestRepository.save(request);
        audit(user.getEmail(), "SCENARIO_APPROVED", id, "Scenarios approved for " + request.getJiraTicketId());
        return toDetail(request);
    }

    @Transactional(readOnly = true)
    public List<GenerationDetailDto> listForUser(User user) {
        return generationRequestRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .map(this::toDetail)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<GenerationDetailDto> listAll() {
        return generationRequestRepository.findAllByOrderByCreatedAtDesc().stream()
                .limit(50)
                .map(this::toDetail)
                .toList();
    }

    @Transactional
    public GenerationDetailDto generateCode(UUID id, User user) {
        GenerationRequest request = requireRequest(id);
        if (generatedArtifactRepository.findByGenerationRequestId(id).isEmpty()) {
            Project project = request.getProject();
            AiAnalysisResult ai = aiGenerationService.analyzeAndGenerate(
                    request.getJiraTicketId(),
                    request.getTitle(),
                    request.getRequirementSummary(),
                    project != null ? project.getFramework() : "Java + Selenium + Cucumber + POM"
            );
            if (ai.getArtifacts() != null && !ai.getArtifacts().isEmpty()) {
                List<GeneratedArtifact> artifacts = new ArrayList<>();
                for (AiAnalysisResult.AiArtifact a : ai.getArtifacts()) {
                    artifacts.add(GeneratedArtifact.builder()
                            .generationRequest(request)
                            .filePath(a.getFilePath())
                            .fileType(a.getFileType())
                            .language(a.getLanguage())
                            .content(a.getContent())
                            .build());
                }
                generatedArtifactRepository.saveAll(artifacts);
            } else {
                seedArtifacts(request);
            }
        }
        request.setStatus("CODE_GENERATED");
        generationRequestRepository.save(request);
        audit(user.getEmail(), "CODE_GENERATION", id,
                "Code generation completed for " + request.getJiraTicketId() + " via " + aiGenerationService.modeLabel());
        return toDetail(request);
    }

    @Transactional(readOnly = true)
    public List<GenerationDetailDto.ArtifactDto> listArtifacts(UUID id) {
        requireRequest(id);
        return generatedArtifactRepository.findByGenerationRequestId(id).stream()
                .map(this::toArtifactDto)
                .toList();
    }

    @Transactional
    public GenerationDetailDto validate(UUID id, User user) {
        GenerationRequest request = requireRequest(id);
        TestExecutionService.ExecutionResult result = testExecutionService.run(request);

        ValidationRun run = validationRunRepository
                .findFirstByGenerationRequestIdOrderByCompletedAtDesc(id)
                .orElseGet(() -> ValidationRun.builder().generationRequest(request).build());
        run.setStatus(result.getStatus());
        run.setStructurePassed(result.isStructurePassed());
        run.setSyntaxPassed(result.isSyntaxPassed());
        run.setLocatorChecksPassed(result.isLocatorChecksPassed());
        run.setStepBindingPassed(result.isStepBindingPassed());
        run.setCompilerLogs(result.getLogs());
        run.setExecutionTimeMs(result.getExecutionTimeMs());
        run.setCompletedAt(LocalDateTime.now());
        validationRunRepository.save(run);

        boolean passed = "PASSED".equalsIgnoreCase(result.getStatus());
        request.setStatus(passed ? "VALIDATED" : "VALIDATION_FAILED");
        generationRequestRepository.save(request);
        audit(user.getEmail(), "VALIDATION_" + result.getStatus(), id,
                "Validation " + result.getStatus() + " (execution " + result.getExecutionStatus() + ") for "
                        + request.getJiraTicketId());
        return toDetail(request);
    }

    @Transactional
    public GenerationDetailDto deliver(UUID id, User user) {
        GenerationRequest request = requireRequest(id);
        String ticket = request.getJiraTicketId() != null ? request.getJiraTicketId() : "JIRA-0000";
        String commitMessage = "test: add automation for " + ticket;

        Project project = request.getProject();
        String folderPrefix = project != null ? project.resolveAutomationFolder() : "src/test";
        List<GitLabClient.FileChange> files = generatedArtifactRepository.findByGenerationRequestId(id).stream()
                .map(a -> GitLabClient.FileChange.builder()
                        .path(prefixDeliveryPath(folderPrefix, a.getFilePath()))
                        .content(a.getContent())
                        .build())
                .toList();

        GitLabClient.DeliveryTarget target = GitLabClient.DeliveryTarget.builder()
                .repoUrl(request.getTargetRepo() != null
                        ? request.getTargetRepo()
                        : (project != null ? project.resolveAutomationRepoUrl() : null))
                .defaultBranch(request.getTargetBranch() != null
                        ? request.getTargetBranch()
                        : (project != null ? project.resolveAutomationBranch() : "main"))
                .folder(folderPrefix)
                .gitlabProjectId(project != null ? project.getAutomationGitlabProjectId() : null)
                .build();

        String provider = project != null ? project.resolveGitProvider() : "GITLAB";
        String userToken = resolveUserScmToken(user.getEmail(), provider);
        GitLabClient.DeliveryResult result = "GITHUB".equals(provider)
                ? gitHubClient.deliver(ticket, commitMessage, files, target, userToken)
                : gitLabClient.deliver(ticket, commitMessage, files, target, userToken);
        if ("FAILED".equalsIgnoreCase(result.getStatus())) {
            audit(user.getEmail(), "DELIVER_AUTOMATION_MR", id, result.getMessage());
            throw new IllegalArgumentException(result.getMessage());
        }

        GitDelivery delivery = gitDeliveryRepository
                .findFirstByGenerationRequestIdOrderByDeliveredAtDesc(id)
                .orElseGet(() -> GitDelivery.builder().generationRequest(request).build());
        delivery.setBranchName(result.getBranchName());
        delivery.setCommitSha(result.getCommitSha());
        delivery.setCommitMessage(result.getCommitMessage());
        delivery.setMergeRequestUrl(result.getMergeRequestUrl());
        delivery.setStatus(result.getStatus());
        delivery.setDeliveredAt(LocalDateTime.now());
        gitDeliveryRepository.save(delivery);

        request.setStatus("DELIVERED");
        generationRequestRepository.save(request);

        String mode = result.isLive() ? "LIVE" : "OFFLINE";
        String scmLabel = "GITHUB".equals(provider) ? "GitHub" : "GitLab";
        audit(user.getEmail(), "DELIVER_AUTOMATION_MR", id,
                "Automation pushed to " + scmLabel + " (" + mode + ") " + ticket + " — " + result.getMessage());
        String title = result.isLive()
                ? ("GITHUB".equals(provider) ? "PR created on automation repo" : "MR created on automation repo")
                : ("Delivery recorded (offline " + scmLabel + ")");
        String msg = "Branch: " + result.getBranchName() + "\nMR: " + result.getMergeRequestUrl() + "\n"
                + result.getMessage() + " for " + ticket;
        notificationDispatchService.notifyUser(
                user.getEmail(),
                NotificationDispatchService.Channel.DELIVERY,
                title,
                msg,
                "SUCCESS",
                delivery.getMergeRequestUrl(),
                "[AutoCase] Delivery " + mode + " for " + ticket
        );

        return toDetail(request);
    }

    private String resolveUserScmToken(String email, String provider) {
        String key = "GITHUB".equalsIgnoreCase(provider) ? "GITHUB" : "GITLAB";
        return integrationRepository.findByUserEmailIgnoreCaseAndProviderIgnoreCase(email, key)
                .filter(i -> "CONNECTED".equalsIgnoreCase(i.getStatus()))
                .map(Integration::getAccessToken)
                .filter(t -> t != null && !t.isBlank())
                .orElse(null);
    }

    private Project resolveProject(CreateGenerationRequest input, User user) {
        if (input.getProjectId() != null) {
            return projectRepository.findById(input.getProjectId())
                    .orElseThrow(() -> new IllegalArgumentException("Project not found"));
        }
        String key = input.getProjectKey() != null && !input.getProjectKey().isBlank()
                ? input.getProjectKey().trim()
                : "ACWEB";
        return projectRepository.findByProjectKeyIgnoreCase(key).orElseGet(() ->
                projectRepository.save(Project.builder()
                        .name("AutoCase Web")
                        .projectKey(key.toUpperCase())
                        .description("Analyze autocase-web (A); deliver tests to autocase-web-automation (B)")
                        .sourceRepoUrl("https://gitlab.com/autocase/autocase-web.git")
                        .sourceBranch("main")
                        .sourceGitlabProjectId("autocase/autocase-web")
                        .defaultRepoUrl("https://gitlab.com/autocase/autocase-web-automation.git")
                        .automationRepoUrl("https://gitlab.com/autocase/autocase-web-automation.git")
                        .automationGitlabProjectId("autocase/autocase-web-automation")
                        .defaultBranch("main")
                        .framework("Java + Selenium + Cucumber + POM")
                        .owner(user)
                        .build()));
    }

    private void seedBlueprintScenarios(GenerationRequest request) {
        List<TestScenario> scenarios = List.of(
                scenario(request, 1, "TC-01", "Happy path for linked A→B project", "Positive",
                        "Select an AutoCase project and verify source and automation repos are shown."),
                scenario(request, 2, "TC-02", "Invalid ticket id validation", "Negative",
                        "Enter an invalid ticket id and verify validation messaging."),
                scenario(request, 3, "TC-03", "Empty required fields", "Validation",
                        "Continue with empty required fields and verify blocking validation."),
                scenario(request, 4, "TC-04", "Analyze source commit on repo A", "Functional",
                        "Enable commit analysis and verify requirement summary includes changed files."),
                scenario(request, 5, "TC-05", "Generated code targets automation repo B", "Functional",
                        "Confirm artifact paths match the automation project framework layout."),
                scenario(request, 6, "TC-06", "Open generation history detail", "Navigation",
                        "From History, open a generation and verify status timeline loads."),
                scenario(request, 7, "TC-07", "Clear wizard intake fields", "Functional",
                        "Reset Step 1 fields and verify form returns to defaults.")
        );
        testScenarioRepository.saveAll(scenarios);
    }

    private TestScenario scenario(GenerationRequest request, int order, String code, String title, String type, String description) {
        return TestScenario.builder()
                .generationRequest(request)
                .title(code + ": " + title)
                .scenarioType(type)
                .description(description)
                .bddGherkin("Scenario: " + title + "\n  Given the user is on AutoCase\n  When the action for " + code + " is performed\n  Then the expected outcome is verified")
                .status("DRAFT")
                .orderIndex(order)
                .build();
    }

    private void seedArtifacts(GenerationRequest request) {
        generatedArtifactRepository.saveAll(List.of(
                GeneratedArtifact.builder()
                        .generationRequest(request)
                        .filePath("src/test/resources/features/dual_repo_wizard.feature")
                        .fileType("FEATURE")
                        .language("Cucumber Gherkin")
                        .content("""
                                Feature: AutoCase dual-repo wizard
                                  Scenario: Show A and B repos
                                    Given the user opens Create Automation
                                    When the user selects project ACWEB
                                    Then source and automation repos are visible
                                """)
                        .build(),
                GeneratedArtifact.builder()
                        .generationRequest(request)
                        .filePath("src/test/java/com/autocase/pages/WizardPage.java")
                        .fileType("PAGE_OBJECT")
                        .language("Java")
                        .content("package com.autocase.pages;\npublic class WizardPage {\n  public void open() {}\n  public void selectProject(String key) {}\n  public void assertReposVisible() {}\n}")
                        .build(),
                GeneratedArtifact.builder()
                        .generationRequest(request)
                        .filePath("src/test/java/com/autocase/steps/WizardSteps.java")
                        .fileType("STEP_DEF")
                        .language("Java")
                        .content("""
                                package com.autocase.steps;
                                import io.cucumber.java.en.Given;
                                import io.cucumber.java.en.When;
                                import io.cucumber.java.en.Then;
                                import com.autocase.pages.WizardPage;
                                public class WizardSteps {
                                  private final WizardPage page = new WizardPage();
                                  @Given("the user opens Create Automation")
                                  public void openWizard() { page.open(); }
                                  @When("the user selects project ACWEB")
                                  public void selectProject() { page.selectProject("ACWEB"); }
                                  @Then("source and automation repos are visible")
                                  public void assertRepos() { page.assertReposVisible(); }
                                }
                                """)
                        .build()
        ));
    }

    private GenerationRequest requireRequest(UUID id) {
        return generationRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Generation request not found"));
    }

    private void audit(String email, String action, UUID entityId, String details) {
        auditEventRepository.save(AuditEvent.builder()
                .actorEmail(email)
                .action(action)
                .entityType("GenerationRequest")
                .entityId(entityId.toString())
                .details(details)
                .outcome("Completed")
                .build());
    }

    private GenerationDetailDto toDetail(GenerationRequest request) {
        List<GenerationDetailDto.ScenarioDto> scenarios = testScenarioRepository
                .findByGenerationRequestIdOrderByOrderIndexAsc(request.getId()).stream()
                .map(this::toScenarioDto)
                .toList();
        List<GenerationDetailDto.ArtifactDto> artifacts = generatedArtifactRepository
                .findByGenerationRequestId(request.getId()).stream()
                .map(this::toArtifactDto)
                .toList();

        GenerationDetailDto.ValidationDto validation = validationRunRepository
                .findFirstByGenerationRequestIdOrderByCompletedAtDesc(request.getId())
                .map(v -> GenerationDetailDto.ValidationDto.builder()
                        .status(v.getStatus())
                        .structurePassed(v.isStructurePassed())
                        .syntaxPassed(v.isSyntaxPassed())
                        .locatorChecksPassed(v.isLocatorChecksPassed())
                        .stepBindingPassed(v.isStepBindingPassed())
                        .executionStatus(v.getCompilerLogs() != null && v.getCompilerLogs().contains("External runner PASSED")
                                ? "PASSED"
                                : (v.getCompilerLogs() != null && v.getCompilerLogs().contains("External runner")
                                ? "FAILED"
                                : "NOT_RUN"))
                        .summary(v.getCompilerLogs())
                        .executionTimeMs(v.getExecutionTimeMs())
                        .build())
                .orElse(null);

        GenerationDetailDto.DeliveryDto delivery = gitDeliveryRepository
                .findFirstByGenerationRequestIdOrderByDeliveredAtDesc(request.getId())
                .map(d -> GenerationDetailDto.DeliveryDto.builder()
                        .status(d.getStatus())
                        .branchName(d.getBranchName())
                        .commitSha(d.getCommitSha())
                        .commitMessage(d.getCommitMessage())
                        .mergeRequestUrl(d.getMergeRequestUrl())
                        .build())
                .orElse(null);

        Project project = request.getProject();
        return GenerationDetailDto.builder()
                .id(request.getId())
                .status(request.getStatus())
                .title(request.getTitle())
                .jiraTicketId(request.getJiraTicketId())
                .instructionType(request.getInstructionType())
                .projectKey(project != null ? project.getProjectKey() : null)
                .projectName(project != null ? project.getName() : null)
                .targetRepo(request.getTargetRepo())
                .targetBranch(request.getTargetBranch())
                .targetFolder(request.getTargetFolder())
                .sourceRepo(request.getSourceRepo())
                .sourceCommitSha(request.getSourceCommitSha())
                .sourceCommitMessage(request.getSourceCommitMessage())
                .triggerType(request.getTriggerType())
                .framework(project != null ? project.getFramework() : "Java + Selenium + Cucumber + POM")
                .requirementSummary(request.getRequirementSummary())
                .observations(request.getObservations())
                .assumptions(request.getAssumptions())
                .detectionConfidence(0.98)
                .language(inferLanguage(project != null ? project.getFramework() : null))
                .buildTool(inferBuildTool(project != null ? project.getFramework() : null))
                .aiMode(aiGenerationService.modeLabel())
                .scenarios(scenarios)
                .artifacts(artifacts)
                .validation(validation)
                .delivery(delivery)
                .createdAt(request.getCreatedAt())
                .updatedAt(request.getUpdatedAt())
                .build();
    }

    private GenerationDetailDto.ScenarioDto toScenarioDto(TestScenario s) {
        String code = "TC";
        if (s.getTitle() != null && s.getTitle().startsWith("TC-")) {
            code = s.getTitle().substring(0, Math.min(5, s.getTitle().length()));
        }
        return GenerationDetailDto.ScenarioDto.builder()
                .id(s.getId())
                .code(code)
                .title(s.getTitle())
                .scenarioType(s.getScenarioType())
                .description(s.getDescription())
                .status(s.getStatus())
                .orderIndex(s.getOrderIndex() != null ? s.getOrderIndex() : 0)
                .build();
    }

    private GenerationDetailDto.ArtifactDto toArtifactDto(GeneratedArtifact a) {
        return GenerationDetailDto.ArtifactDto.builder()
                .id(a.getId())
                .filePath(a.getFilePath())
                .fileType(a.getFileType())
                .language(a.getLanguage())
                .content(a.getContent())
                .build();
    }

    /** Join folder prefix with artifact path without duplicating segments. */
    static String prefixDeliveryPath(String folder, String filePath) {
        String path = filePath == null ? "" : filePath.trim().replace('\\', '/');
        while (path.startsWith("/")) path = path.substring(1);
        String prefix = folder == null ? "" : folder.trim().replace('\\', '/');
        while (prefix.startsWith("/")) prefix = prefix.substring(1);
        while (prefix.endsWith("/")) prefix = prefix.substring(0, prefix.length() - 1);
        if (prefix.isBlank()) return path;
        if (path.isBlank()) return prefix;
        if (path.equals(prefix) || path.startsWith(prefix + "/")) return path;
        // Avoid doubling common roots like src/test/... when folder is also src/test
        return prefix + "/" + path;
    }
}
