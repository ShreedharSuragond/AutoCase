package com.example.autocase.ai;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiGenerationService {

    private static final Pattern JSON_BLOCK = Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);

    private final AiProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();

    public boolean isLive() {
        return properties.isLiveConfigured();
    }

    public String modeLabel() {
        return isLive() ? "LIVE" : "STUB";
    }

    public AiAnalysisResult analyzeAndGenerate(String ticketId, String title, String manualRequirement, String framework) {
        if (isLive()) {
            try {
                AiAnalysisResult live = callOpenAi(ticketId, title, manualRequirement, framework);
                if (live.getScenarios() == null || live.getScenarios().isEmpty()) {
                    log.warn("Live AI returned no scenarios — falling back to contextual stub");
                } else {
                    return live;
                }
            } catch (Exception ex) {
                log.warn("Live AI call failed, falling back to stub: {}", ex.getMessage());
            }
        }
        return stubGenerate(ticketId, title, manualRequirement, framework);
    }

    /**
     * Optional vision pass for screenshots when OpenAI is configured.
     */
    public String describeScreenshot(byte[] imageBytes, String contentType, String fileName) {
        if (!isLive() || imageBytes == null || imageBytes.length == 0) {
            return "";
        }
        try {
            String mime = (contentType != null && contentType.startsWith("image/"))
                    ? contentType
                    : "image/png";
            String b64 = java.util.Base64.getEncoder().encodeToString(imageBytes);
            String dataUrl = "data:" + mime + ";base64," + b64;

            java.util.Map<String, Object> imagePart = java.util.Map.of(
                    "type", "image_url",
                    "image_url", java.util.Map.of("url", dataUrl)
            );
            java.util.Map<String, Object> textPart = java.util.Map.of(
                    "type", "text",
                    "text", "Describe this UI screenshot for test automation. List visible controls, labels, and likely user flows in under 120 words. File: "
                            + (fileName != null ? fileName : "screenshot")
            );

            String body = objectMapper.writeValueAsString(java.util.Map.of(
                    "model", properties.getModel(),
                    "temperature", 0.1,
                    "max_tokens", 400,
                    "messages", List.of(
                            java.util.Map.of(
                                    "role", "user",
                                    "content", List.of(textPart, imagePart)
                            )
                    )
            ));

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(trimSlash(properties.getBaseUrl()) + "/chat/completions"))
                    .timeout(Duration.ofSeconds(Math.min(45, properties.getTimeoutSeconds())))
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                log.warn("Vision HTTP {}: {}", response.statusCode(), response.body());
                return "";
            }
            JsonNode root = objectMapper.readTree(response.body());
            return root.path("choices").path(0).path("message").path("content").asText("").trim();
        } catch (Exception ex) {
            log.warn("Screenshot vision failed: {}", ex.getMessage());
            return "";
        }
    }

    private AiAnalysisResult callOpenAi(String ticketId, String title, String manualRequirement, String framework) throws Exception {
        String fw = framework != null && !framework.isBlank()
                ? framework
                : "Java + Selenium + Cucumber + POM";
        String context = manualRequirement != null && !manualRequirement.isBlank()
                ? manualRequirement.trim()
                : "No extra requirement text provided — invent only what is necessary from the ticket title.";

        String system = """
                You are AutoCase AI, a senior SDET. Produce high-quality, executable-oriented test design.
                Always respond with a single JSON object only (no markdown outside JSON).
                Prefer concrete UI/API steps, clear assertions, and realistic data.
                Never invent credentials or secrets; use placeholders like <username>.
                """;

        String userPrompt = """
                Build automation-ready test cases for this requirement.

                Ticket/ref: %s
                Title: %s
                Target framework: %s

                Requirement / ticket / notes / vision context:
                ---
                %s
                ---

                Return ONLY valid JSON with this exact shape:
                {
                  "title": "short feature title",
                  "requirementSummary": "2-4 sentence summary of what must be verified",
                  "observations": "facts taken from the inputs (not guesses)",
                  "assumptions": "explicit assumptions needed to automate",
                  "scenarios": [
                    {
                      "code": "TC-01",
                      "title": "short scenario name",
                      "scenarioType": "Positive|Negative|Validation|Boundary|Functional|Navigation|API|Security",
                      "description": "what is being verified and why it matters",
                      "bddGherkin": "Scenario: ...\\n  Given ...\\n  When ...\\n  Then ..."
                    }
                  ],
                  "artifacts": [
                    {
                      "filePath": "path matching the target framework",
                      "fileType": "FEATURE|PAGE_OBJECT|STEP_DEF|SPEC|TEST",
                      "language": "Cucumber Gherkin|Java|TypeScript|Python",
                      "content": "full file content"
                    }
                  ]
                }

                Rules:
                1. Generate 6-8 scenarios covering happy path, validation, negative/empty, edge/boundary, and at least one navigation or API case when relevant.
                2. Each bddGherkin MUST include Given / When / Then (And allowed). Steps must be specific to THIS requirement, not generic placeholders.
                3. Artifacts MUST match the target framework:
                   - Java Selenium+Cucumber: .feature + Page Object + Step defs
                   - Playwright TS/JS: *.spec.ts + page object
                   - Python Playwright/pytest: test_*.py + page helper
                   - API/RestAssured: API test class + client/helper
                4. Page objects / specs should use getByRole/getByTestId/css id where sensible; avoid brittle absolute XPaths.
                5. Keep file contents complete enough to compile/run with TODOs only for environment-specific URLs.
                """.formatted(
                ticketId != null ? ticketId : "REQ",
                title != null ? title : "",
                fw,
                context
        );

        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "model", properties.getModel(),
                "temperature", 0.25,
                "response_format", java.util.Map.of("type", "json_object"),
                "messages", List.of(
                        java.util.Map.of("role", "system", "content", system),
                        java.util.Map.of("role", "user", "content", userPrompt)
                )
        ));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(trimSlash(properties.getBaseUrl()) + "/chat/completions"))
                .timeout(Duration.ofSeconds(Math.max(30, properties.getTimeoutSeconds())))
                .header("Authorization", "Bearer " + properties.getApiKey())
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 300) {
            throw new IllegalStateException("AI HTTP " + response.statusCode() + ": " + truncate(response.body()));
        }

        JsonNode root = objectMapper.readTree(response.body());
        String content = root.path("choices").path(0).path("message").path("content").asText();
        JsonNode json = parseJsonContent(content);

        List<AiAnalysisResult.AiScenario> scenarios = new ArrayList<>();
        int idx = 1;
        for (JsonNode n : json.path("scenarios")) {
            String code = text(n, "code");
            if (code.isBlank()) {
                code = "TC-" + String.format("%02d", idx);
            }
            String bdd = text(n, "bddGherkin");
            if (bdd.isBlank()) {
                bdd = defaultBdd(text(n, "title"), code);
            }
            scenarios.add(AiAnalysisResult.AiScenario.builder()
                    .code(code)
                    .title(text(n, "title"))
                    .scenarioType(nz(text(n, "scenarioType"), "Functional"))
                    .description(text(n, "description"))
                    .bddGherkin(bdd)
                    .build());
            idx++;
        }

        List<AiAnalysisResult.AiArtifact> artifacts = new ArrayList<>();
        for (JsonNode n : json.path("artifacts")) {
            String path = text(n, "filePath");
            String artContent = text(n, "content");
            if (path.isBlank() || artContent.isBlank()) {
                continue;
            }
            artifacts.add(AiAnalysisResult.AiArtifact.builder()
                    .filePath(path)
                    .fileType(nz(text(n, "fileType"), "FEATURE"))
                    .language(nz(text(n, "language"), "Text"))
                    .content(artContent)
                    .build());
        }

        log.info("Live AI produced {} scenarios and {} artifacts for {}", scenarios.size(), artifacts.size(), ticketId);

        return AiAnalysisResult.builder()
                .title(nz(text(json, "title"), title != null ? title : ticketId))
                .requirementSummary(nz(text(json, "requirementSummary"), context))
                .observations(nz(text(json, "observations"), "Generated from live AI analysis."))
                .assumptions(nz(text(json, "assumptions"), "Assumptions recorded by live AI."))
                .scenarios(scenarios)
                .artifacts(artifacts)
                .mode("LIVE")
                .build();
    }

    private AiAnalysisResult stubGenerate(String ticketId, String title, String manualRequirement, String framework) {
        String featureName = firstNonBlank(title, extractFeatureHint(manualRequirement), "Feature under test");
        String req = firstNonBlank(manualRequirement,
                "As a user I want to complete the workflow described in " + ticketId
                        + " so that business acceptance criteria are verified by automation.");
        String focus = summarizeFocus(req);

        String observations = "STUB mode (set AUTOCASE_AI_PROVIDER=openai + AUTOCASE_AI_API_KEY for live AI). "
                + "Derived from ticket " + ticketId + ": " + focus;
        String assumptions = "Assumption: authentication hooks already exist. "
                + "Assumption: stable selectors (data-testid / role / id) are available. "
                + "Assumption: test data fixtures can be provided outside generated code.";

        List<AiAnalysisResult.AiScenario> scenarios = List.of(
                scenario("TC-01", "Happy path — " + featureName, "Positive",
                        "Verify the primary successful flow for " + ticketId + " using requirement focus: " + focus,
                        req),
                scenario("TC-02", "Required field validation", "Validation",
                        "Verify required inputs block submit and show clear validation for " + featureName, req),
                scenario("TC-03", "Invalid / malformed input", "Negative",
                        "Verify invalid data is rejected with an actionable error for " + featureName, req),
                scenario("TC-04", "Empty / no-results state", "Boundary",
                        "Verify empty-state messaging when no records match for " + featureName, req),
                scenario("TC-05", "Results / confirmation display", "Functional",
                        "Verify success confirmation or result fields after the primary action", req),
                scenario("TC-06", "Navigation / details drill-down", "Navigation",
                        "Verify the user can open related details and return safely", req),
                scenario("TC-07", "Reset / cancel / clear", "Functional",
                        "Verify clear/cancel restores the form without corrupting session state", req)
        );

        String safeClass = toJavaClass(featureName);
        String fw = framework != null ? framework.toLowerCase(Locale.ROOT) : "java";
        List<AiAnalysisResult.AiArtifact> artifacts = buildStubArtifacts(fw, safeClass, featureName, ticketId, req);

        return AiAnalysisResult.builder()
                .title(featureName)
                .requirementSummary(req.length() > 1200 ? req.substring(0, 1200) + "…" : req)
                .observations(observations)
                .assumptions(assumptions)
                .scenarios(scenarios)
                .artifacts(artifacts)
                .mode("STUB")
                .build();
    }

    private List<AiAnalysisResult.AiArtifact> buildStubArtifacts(
            String fw, String safeClass, String featureName, String ticketId, String req
    ) {
        if (fw.contains("playwright") || fw.contains("typescript") || fw.contains("javascript")) {
            String spec = """
                    import { test, expect } from '@playwright/test';
                    import { %sPage } from './pages/%sPage';

                    test.describe('%s — %s', () => {
                      test('TC-01 happy path', async ({ page }) => {
                        const pom = new %sPage(page);
                        await pom.open();
                        await pom.primaryAction();
                        await expect(page.getByTestId('results')).toBeVisible();
                      });

                      test('TC-02 validation blocks empty submit', async ({ page }) => {
                        const pom = new %sPage(page);
                        await pom.open();
                        await pom.submitEmpty();
                        await expect(page.getByRole('alert')).toBeVisible();
                      });
                    });
                    """.formatted(safeClass, safeClass, featureName.replace("'", ""), ticketId, safeClass, safeClass);
            String pageObj = """
                    import { Page, expect } from '@playwright/test';

                    /** Page object stub for %s (%s) */
                    export class %sPage {
                      constructor(private readonly page: Page) {}

                      async open() {
                        await this.page.goto(process.env.APP_BASE_URL || '/');
                      }

                      async primaryAction() {
                        await this.page.getByTestId('primary-action').click();
                      }

                      async submitEmpty() {
                        await this.page.getByRole('button', { name: /submit|search|save/i }).click();
                      }
                    }
                    """.formatted(featureName, ticketId, safeClass);
            return List.of(
                    artifact("tests/" + safeClass.toLowerCase(Locale.ROOT) + ".spec.ts", "SPEC", "TypeScript", spec),
                    artifact("tests/pages/" + safeClass + "Page.ts", "PAGE_OBJECT", "TypeScript", pageObj),
                    artifact("tests/support/fixtures.ts", "STEP_DEF", "TypeScript",
                            "// Shared Playwright fixtures for " + ticketId + "\nexport {};\n")
            );
        }

        if (fw.contains("api") || fw.contains("restassured") || req.toLowerCase(Locale.ROOT).contains("openapi")
                || req.toLowerCase(Locale.ROOT).contains("api documentation")) {
            return List.of(
                    artifact("src/test/java/com/autocase/api/" + safeClass + "ApiTest.java", "TEST", "Java",
                            """
                                    package com.autocase.api;

                                    import io.restassured.RestAssured;
                                    import org.junit.jupiter.api.Test;

                                    /** API tests for %s (%s) */
                                    public class %sApiTest {
                                      @Test
                                      void happyPathReturnsOk() {
                                        RestAssured.given()
                                          .when().get("/api/health")
                                          .then().statusCode(200);
                                      }
                                    }
                                    """.formatted(featureName, ticketId, safeClass)),
                    artifact("src/test/java/com/autocase/api/" + safeClass + "Client.java", "PAGE_OBJECT", "Java",
                            "package com.autocase.api;\n\npublic class " + safeClass
                                    + "Client {\n  public void callPrimaryEndpoint() {\n    // TODO wire endpoint for " + ticketId + "\n  }\n}\n")
            );
        }

        String featureContent = """
                @%s @Regression @%s
                Feature: %s
                  Ticket: %s
                  Summary: %s

                  Scenario: Happy path
                    Given the user is on the application under test
                    When the user completes the primary workflow for %s
                    Then the expected success outcome is displayed

                  Scenario: Required field validation
                    Given the user is on the application under test
                    When the user submits without required fields for %s
                    Then a validation message is shown
                """.formatted(
                safeClass,
                ticketId.replaceAll("[^A-Za-z0-9]", ""),
                featureName,
                ticketId,
                req.replace("\n", " ").replace("\"", "'"),
                ticketId,
                ticketId
        );

        String pageContent = """
                package com.autocase.pages;

                /** Page object stub for %s (%s) */
                public class %sPage {
                  public void open() { /* navigate to app under test */ }
                  public void primaryAction() { /* perform primary workflow */ }
                  public void submitEmpty() { /* submit without required fields */ }
                  public void assertSuccess() { /* assert success state */ }
                  public void assertValidation() { /* assert validation message */ }
                }
                """.formatted(featureName, ticketId, safeClass);

        String stepsContent = """
                package com.autocase.steps;

                import io.cucumber.java.en.Given;
                import io.cucumber.java.en.When;
                import io.cucumber.java.en.Then;
                import com.autocase.pages.%sPage;

                public class %sSteps {
                  private final %sPage page = new %sPage();

                  @Given("the user is on the application under test")
                  public void openApp() { page.open(); }

                  @When("the user completes the primary workflow for %s")
                  public void primaryWorkflow() { page.primaryAction(); }

                  @When("the user submits without required fields for %s")
                  public void submitEmpty() { page.submitEmpty(); }

                  @Then("the expected success outcome is displayed")
                  public void assertSuccess() { page.assertSuccess(); }

                  @Then("a validation message is shown")
                  public void assertValidation() { page.assertValidation(); }
                }
                """.formatted(safeClass, safeClass, safeClass, safeClass, ticketId, ticketId);

        return List.of(
                artifact("src/test/resources/features/" + safeClass.toLowerCase(Locale.ROOT) + ".feature",
                        "FEATURE", "Cucumber Gherkin", featureContent),
                artifact("src/test/java/com/autocase/pages/" + safeClass + "Page.java",
                        "PAGE_OBJECT", "Java", pageContent),
                artifact("src/test/java/com/autocase/steps/" + safeClass + "Steps.java",
                        "STEP_DEF", "Java", stepsContent)
        );
    }

    private AiAnalysisResult.AiScenario scenario(
            String code, String title, String type, String description, String requirement
    ) {
        return AiAnalysisResult.AiScenario.builder()
                .code(code)
                .title(title)
                .scenarioType(type)
                .description(description)
                .bddGherkin(defaultBdd(title, code) + "\n  # Context: " + summarizeFocus(requirement))
                .build();
    }

    private static AiAnalysisResult.AiArtifact artifact(String path, String type, String language, String content) {
        return AiAnalysisResult.AiArtifact.builder()
                .filePath(path)
                .fileType(type)
                .language(language)
                .content(content)
                .build();
    }

    private static String defaultBdd(String title, String code) {
        String name = title != null && !title.isBlank() ? title : code;
        return "Scenario: " + name
                + "\n  Given the user is on the application under test"
                + "\n  When the action for " + code + " is performed"
                + "\n  Then the expected outcome is verified";
    }

    private JsonNode parseJsonContent(String content) throws Exception {
        String raw = content == null ? "" : content.trim();
        try {
            return objectMapper.readTree(raw);
        } catch (Exception first) {
            Matcher m = JSON_BLOCK.matcher(raw);
            if (m.find()) {
                return objectMapper.readTree(m.group(1).trim());
            }
            int start = raw.indexOf('{');
            int end = raw.lastIndexOf('}');
            if (start >= 0 && end > start) {
                return objectMapper.readTree(raw.substring(start, end + 1));
            }
            throw first;
        }
    }

    private static String extractFeatureHint(String requirement) {
        if (requirement == null || requirement.isBlank()) return "";
        String first = requirement.trim().split("\\R")[0].trim();
        if (first.toLowerCase(Locale.ROOT).startsWith("status:")) {
            String[] lines = requirement.trim().split("\\R");
            return lines.length > 0 ? lines[0].trim() : "";
        }
        return first.length() > 80 ? first.substring(0, 80) : first;
    }

    private static String summarizeFocus(String requirement) {
        if (requirement == null || requirement.isBlank()) return "general workflow";
        String compact = requirement.replaceAll("\\s+", " ").trim();
        return compact.length() > 160 ? compact.substring(0, 160) + "…" : compact;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return "";
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText();
    }

    private static String nz(String value, String fallback) {
        return value != null && !value.isBlank() ? value : fallback;
    }

    private static String truncate(String body) {
        if (body == null) return "";
        return body.length() > 400 ? body.substring(0, 400) + "…" : body;
    }

    private static String trimSlash(String url) {
        if (url == null) return "";
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String toJavaClass(String title) {
        String cleaned = title.replaceAll("[^A-Za-z0-9 ]", " ").trim();
        if (cleaned.isBlank()) return "GeneratedFeature";
        StringBuilder sb = new StringBuilder();
        for (String part : cleaned.split("\\s+")) {
            if (part.isBlank()) continue;
            sb.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) sb.append(part.substring(1));
        }
        String result = sb.toString();
        if (result.isEmpty() || !Character.isLetter(result.charAt(0))) result = "Feature" + result;
        return result.length() > 40 ? result.substring(0, 40) : result;
    }
}
