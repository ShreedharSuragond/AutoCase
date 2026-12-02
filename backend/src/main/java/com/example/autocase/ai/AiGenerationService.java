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

@Slf4j
@Service
@RequiredArgsConstructor
public class AiGenerationService {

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
                return callOpenAi(ticketId, title, manualRequirement, framework);
            } catch (Exception ex) {
                log.warn("Live AI call failed, falling back to stub: {}", ex.getMessage());
            }
        }
        return stubGenerate(ticketId, title, manualRequirement, framework);
    }

    private AiAnalysisResult callOpenAi(String ticketId, String title, String manualRequirement, String framework) throws Exception {
        String userPrompt = """
                You are AutoCase AI, an enterprise test-automation assistant.
                Return ONLY valid JSON with this shape:
                {
                  "title": "...",
                  "requirementSummary": "...",
                  "observations": "...",
                  "assumptions": "...",
                  "scenarios": [
                    {"code":"TC-01","title":"...","scenarioType":"Positive|Negative|Validation|Functional|Navigation","description":"...","bddGherkin":"Scenario: ..."}
                  ],
                  "artifacts": [
                    {"filePath":"src/test/resources/features/....feature","fileType":"FEATURE","language":"Cucumber Gherkin","content":"..."},
                    {"filePath":"src/test/java/.../Page.java","fileType":"PAGE_OBJECT","language":"Java","content":"..."},
                    {"filePath":"src/test/java/.../Steps.java","fileType":"STEP_DEF","language":"Java","content":"..."}
                  ]
                }
                Framework/language for generated code: %s
                Ticket/ref: %s
                Title: %s
                Multi-source requirement context (may include Jira, GitLab issue, manual text, screenshot/video notes, existing tests, API docs):
                %s
                Generate 5-7 scenarios. Generate artifacts that match the given framework/language
                (Java Selenium+Cucumber, TypeScript Playwright, Python Playwright/pytest, or API RestAssured/HTTP as appropriate).
                If API documentation is present, include API-focused scenarios/artifacts too.
                Do not invent secrets. Separate observed facts from assumptions.
                """.formatted(
                framework != null ? framework : "Java + Selenium + Cucumber + POM",
                ticketId,
                title != null ? title : "",
                manualRequirement != null && !manualRequirement.isBlank()
                        ? manualRequirement
                        : "No extra manual notes provided."
        );

        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "model", properties.getModel(),
                "temperature", 0.2,
                "response_format", java.util.Map.of("type", "json_object"),
                "messages", List.of(
                        java.util.Map.of("role", "system", "content", "You generate structured test automation artifacts as JSON only."),
                        java.util.Map.of("role", "user", "content", userPrompt)
                )
        ));

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(trimSlash(properties.getBaseUrl()) + "/chat/completions"))
                .timeout(Duration.ofSeconds(properties.getTimeoutSeconds()))
                .header("Authorization", "Bearer " + properties.getApiKey())
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 300) {
            throw new IllegalStateException("AI HTTP " + response.statusCode() + ": " + response.body());
        }

        JsonNode root = objectMapper.readTree(response.body());
        String content = root.path("choices").path(0).path("message").path("content").asText();
        JsonNode json = objectMapper.readTree(content);

        List<AiAnalysisResult.AiScenario> scenarios = new ArrayList<>();
        for (JsonNode n : json.path("scenarios")) {
            scenarios.add(AiAnalysisResult.AiScenario.builder()
                    .code(text(n, "code"))
                    .title(text(n, "title"))
                    .scenarioType(text(n, "scenarioType"))
                    .description(text(n, "description"))
                    .bddGherkin(text(n, "bddGherkin"))
                    .build());
        }

        List<AiAnalysisResult.AiArtifact> artifacts = new ArrayList<>();
        for (JsonNode n : json.path("artifacts")) {
            artifacts.add(AiAnalysisResult.AiArtifact.builder()
                    .filePath(text(n, "filePath"))
                    .fileType(text(n, "fileType"))
                    .language(text(n, "language"))
                    .content(text(n, "content"))
                    .build());
        }

        return AiAnalysisResult.builder()
                .title(text(json, "title"))
                .requirementSummary(text(json, "requirementSummary"))
                .observations(text(json, "observations"))
                .assumptions(text(json, "assumptions"))
                .scenarios(scenarios)
                .artifacts(artifacts)
                .mode("LIVE")
                .build();
    }

    private AiAnalysisResult stubGenerate(String ticketId, String title, String manualRequirement, String framework) {
        String featureName = (title != null && !title.isBlank()) ? title.trim() : "Feature under test";
        String req = (manualRequirement != null && !manualRequirement.isBlank())
                ? manualRequirement.trim()
                : "As a user I want to complete the workflow described in " + ticketId
                + " so that business acceptance criteria are verified by automation.";

        String observations = "Observed from inputs for " + ticketId + ": requirement text provided"
                + (manualRequirement != null && !manualRequirement.isBlank() ? "; manual notes attached" : "")
                + "; target framework " + (framework != null ? framework : "Java Selenium Cucumber") + ".";
        String assumptions = "Assumption: happy-path and validation paths are in scope. "
                + "Assumption: authentication is already handled by existing test hooks. "
                + "Assumption: selectors will use stable data-testid/id attributes where available.";

        List<AiAnalysisResult.AiScenario> scenarios = List.of(
                scenario("TC-01", "Happy path for " + featureName, "Positive",
                        "Verify the primary successful flow for " + ticketId + "."),
                scenario("TC-02", "Invalid input validation", "Validation",
                        "Verify validation messaging for invalid user input."),
                scenario("TC-03", "Empty required fields", "Validation",
                        "Verify required-field handling when inputs are blank."),
                scenario("TC-04", "No matching results / empty state", "Negative",
                        "Verify empty-state behavior when no records match."),
                scenario("TC-05", "Results presentation", "Functional",
                        "Verify key result fields/columns are displayed correctly."),
                scenario("TC-06", "Secondary navigation / details", "Navigation",
                        "Verify user can open details from the results."),
                scenario("TC-07", "Reset / clear controls", "Functional",
                        "Verify clear/reset restores the form and results.")
        );

        String safeClass = toJavaClass(featureName);
        String fw = framework != null ? framework.toLowerCase(Locale.ROOT) : "java";
        List<AiAnalysisResult.AiArtifact> artifacts;
        if (fw.contains("playwright") || fw.contains("typescript") || fw.contains("javascript")) {
            String spec = """
                    import { test, expect } from '@playwright/test';

                    test.describe('%s', () => {
                      test('happy path for %s', async ({ page }) => {
                        await page.goto('/');
                        await page.getByTestId('primary-action').click();
                        await expect(page.getByTestId('results')).toBeVisible();
                      });
                    });
                    """.formatted(featureName.replace("'", ""), ticketId);
            artifacts = List.of(
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("tests/" + safeClass.toLowerCase(Locale.ROOT) + ".spec.ts")
                            .fileType("FEATURE")
                            .language("TypeScript")
                            .content(spec)
                            .build(),
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("tests/pages/" + safeClass + "Page.ts")
                            .fileType("PAGE_OBJECT")
                            .language("TypeScript")
                            .content("export class " + safeClass + "Page { constructor(private page: any) {} }")
                            .build(),
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("tests/support/fixtures.ts")
                            .fileType("STEP_DEF")
                            .language("TypeScript")
                            .content("// Playwright fixtures for " + ticketId)
                            .build()
            );
        } else if (fw.contains("api") || fw.contains("restassured") || req.toLowerCase(Locale.ROOT).contains("openapi")
                || req.toLowerCase(Locale.ROOT).contains("api documentation")) {
            artifacts = List.of(
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("src/test/java/com/autocase/api/" + safeClass + "ApiTest.java")
                            .fileType("FEATURE")
                            .language("Java")
                            .content("package com.autocase.api;\nimport io.restassured.RestAssured;\nimport org.junit.jupiter.api.Test;\n\npublic class "
                                    + safeClass + "ApiTest {\n  @Test\n  void happyPath() {\n    RestAssured.given().when().get(\"/api/health\").then().statusCode(200);\n  }\n}")
                            .build(),
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("src/test/resources/api/" + safeClass.toLowerCase(Locale.ROOT) + ".http")
                            .fileType("PAGE_OBJECT")
                            .language("HTTP")
                            .content("### " + featureName + "\nGET {{baseUrl}}/api/health\n")
                            .build(),
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("src/test/java/com/autocase/api/" + safeClass + "Client.java")
                            .fileType("STEP_DEF")
                            .language("Java")
                            .content("package com.autocase.api;\npublic class " + safeClass + "Client {\n  public void callEndpoint() { /* API client for " + ticketId + " */ }\n}")
                            .build()
            );
        } else {
            String featureContent = """
                    @%s @Regression
                    Feature: %s
                      Ticket: %s
                      %s

                      Scenario: Happy path
                        Given the user is on the application under test
                        When the user performs the primary action for %s
                        Then the expected success outcome is displayed
                    """.formatted(safeClass, featureName, ticketId, req.replace("\n", " "), ticketId);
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

                      @When("the user performs the primary action for %s")
                      public void primaryAction() { page.primaryAction(); }

                      @Then("the expected success outcome is displayed")
                      public void assertSuccess() { page.assertSuccess(); }
                    }
                    """.formatted(safeClass, safeClass, safeClass, safeClass, ticketId);
            artifacts = List.of(
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("src/test/resources/features/" + safeClass.toLowerCase(Locale.ROOT) + ".feature")
                            .fileType("FEATURE")
                            .language("Cucumber Gherkin")
                            .content(featureContent)
                            .build(),
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("src/test/java/com/autocase/pages/" + safeClass + "Page.java")
                            .fileType("PAGE_OBJECT")
                            .language("Java")
                            .content("package com.autocase.pages;\npublic class " + safeClass
                                    + "Page {\n  public void open() {}\n  public void primaryAction() {}\n  public void assertSuccess() {}\n}")
                            .build(),
                    AiAnalysisResult.AiArtifact.builder()
                            .filePath("src/test/java/com/autocase/steps/" + safeClass + "Steps.java")
                            .fileType("STEP_DEF")
                            .language("Java")
                            .content(stepsContent)
                            .build()
            );
        }

        return AiAnalysisResult.builder()
                .title(featureName)
                .requirementSummary(req)
                .observations(observations)
                .assumptions(assumptions)
                .scenarios(scenarios)
                .artifacts(artifacts)
                .mode("STUB")
                .build();
    }

    private AiAnalysisResult.AiScenario scenario(String code, String title, String type, String description) {
        return AiAnalysisResult.AiScenario.builder()
                .code(code)
                .title(title)
                .scenarioType(type)
                .description(description)
                .bddGherkin("Scenario: " + title + "\n  Given the user is on the application under test\n  When the action for " + code + " is performed\n  Then the expected outcome is verified")
                .build();
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() ? "" : v.asText();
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
        if (!Character.isLetter(result.charAt(0))) result = "Feature" + result;
        return result.length() > 40 ? result.substring(0, 40) : result;
    }
}
