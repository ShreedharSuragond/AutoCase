package com.example.autocase.playwright;

import com.example.autocase.ai.AiAnalysisResult;
import com.example.autocase.ai.AiGenerationService;
import com.example.autocase.automation.CreateGenerationRequest;
import com.example.autocase.automation.GenerationDetailDto;
import com.example.autocase.automation.GenerationPipelineService;
import com.example.autocase.user.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class PlaywrightRecorderService {

    /** page.getByX(...).action(...) or page.locator(...).action(...) */
    private static final Pattern CHAINED = Pattern.compile(
            "(?:await\\s+)?page\\.(getByRole|getByLabel|getByPlaceholder|getByText|getByTestId|locator)\\((.+?)\\)\\.(click|fill|check|uncheck|selectOption|hover|press)\\(([^)]*)\\)\\s*;?",
            Pattern.CASE_INSENSITIVE
    );

    /** page.action('selector', ...) legacy codegen */
    private static final Pattern DIRECT = Pattern.compile(
            "(?:await\\s+)?page\\.(click|fill|check|uncheck|selectOption|hover|press)\\((.+)\\)\\s*;?",
            Pattern.CASE_INSENSITIVE
    );

    private final AiGenerationService aiGenerationService;
    private final GenerationPipelineService generationPipelineService;

    public List<RecordedElementDto> parseCodegen(String paste) {
        List<RecordedElementDto> out = new ArrayList<>();
        if (paste == null || paste.isBlank()) return out;
        AtomicInteger order = new AtomicInteger(1);
        for (String rawLine : paste.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("//") || line.startsWith("import ")
                    || line.startsWith("test(") || line.startsWith("test.describe")
                    || line.startsWith("const ") || line.startsWith("let ") || line.equals("{") || line.equals("}")) {
                continue;
            }
            // Strip trailing comments
            int comment = line.indexOf("//");
            if (comment > 0) line = line.substring(0, comment).trim();

            Matcher chained = CHAINED.matcher(line);
            if (chained.find()) {
                RecordedElementDto el = fromChained(
                        chained.group(1), chained.group(2), chained.group(3), chained.group(4), order.getAndIncrement());
                if (el != null) out.add(el);
                continue;
            }
            Matcher direct = DIRECT.matcher(line);
            if (direct.find()) {
                RecordedElementDto el = fromDirect(direct.group(1), direct.group(2), order.getAndIncrement());
                if (el != null) out.add(el);
            }
        }
        return out;
    }

    @Transactional
    public PlaywrightGenerateResponse generate(PlaywrightGenerateRequest request, User user) {
        List<RecordedElementDto> elements = new ArrayList<>();
        if (request.getElements() != null) {
            elements.addAll(request.getElements().stream()
                    .filter(e -> e.getSelector() != null && !e.getSelector().isBlank())
                    .toList());
        }
        if (request.getCodegenPaste() != null && !request.getCodegenPaste().isBlank()) {
            for (RecordedElementDto parsed : parseCodegen(request.getCodegenPaste())) {
                boolean dup = elements.stream().anyMatch(e ->
                        nullSafe(e.getSelector()).equalsIgnoreCase(nullSafe(parsed.getSelector()))
                                && nullSafe(e.getAction()).equalsIgnoreCase(nullSafe(parsed.getAction())));
                if (!dup) elements.add(parsed);
            }
        }
        if (elements.isEmpty()) {
            throw new IllegalArgumentException(
                    "Add at least one element, or paste Playwright codegen (e.g. page.getByRole(...).click())");
        }

        AtomicInteger idx = new AtomicInteger(1);
        elements.forEach(e -> {
            if (e.getOrderIndex() == null) e.setOrderIndex(idx.getAndIncrement());
            if (e.getName() == null || e.getName().isBlank()) {
                e.setName(guessName(e.getSelector(), e.getAction()));
            }
            if (e.getSelectorType() == null || e.getSelectorType().isBlank()) e.setSelectorType("css");
            if (e.getAction() == null || e.getAction().isBlank()) e.setAction("click");
        });
        elements.sort(Comparator.comparing(e -> e.getOrderIndex() == null ? 999 : e.getOrderIndex()));

        String elementBrief = buildElementBrief(request.getFlowName(), request.getTargetUrl(), elements);
        AiAnalysisResult ai = aiGenerationService.analyzeAndGenerate(
                "PW-REC",
                request.getFlowName(),
                elementBrief,
                "TypeScript + Playwright"
        );

        List<PlaywrightGenerateResponse.ScenarioOut> scenarios = buildScenarios(request.getFlowName(), elements);
        if (ai.getScenarios() != null && !ai.getScenarios().isEmpty() && aiGenerationService.isLive()) {
            scenarios = ai.getScenarios().stream()
                    .map(s -> PlaywrightGenerateResponse.ScenarioOut.builder()
                            .code(s.getCode())
                            .title(s.getTitle())
                            .scenarioType(s.getScenarioType())
                            .description(s.getDescription())
                            .bddGherkin(s.getBddGherkin())
                            .build())
                    .toList();
        }

        List<PlaywrightGenerateResponse.ArtifactOut> artifacts = List.of(
                PlaywrightGenerateResponse.ArtifactOut.builder()
                        .filePath("tests/" + slug(request.getFlowName()) + ".spec.ts")
                        .fileType("TEST")
                        .language("TypeScript")
                        .content(buildSpecFile(request.getFlowName(), request.getTargetUrl(), elements))
                        .build(),
                PlaywrightGenerateResponse.ArtifactOut.builder()
                        .filePath("pages/" + toPascal(request.getFlowName()) + "Page.ts")
                        .fileType("PAGE_OBJECT")
                        .language("TypeScript")
                        .content(buildPageObject(request.getFlowName(), elements))
                        .build(),
                PlaywrightGenerateResponse.ArtifactOut.builder()
                        .filePath("features/" + slug(request.getFlowName()) + ".feature")
                        .fileType("FEATURE")
                        .language("Gherkin")
                        .content(buildFeatureFile(request.getFlowName(), request.getTargetUrl(), elements, scenarios))
                        .build(),
                PlaywrightGenerateResponse.ArtifactOut.builder()
                        .filePath("elements/" + slug(request.getFlowName()) + ".elements.json")
                        .fileType("ELEMENTS")
                        .language("JSON")
                        .content(buildElementsJson(request.getTargetUrl(), elements))
                        .build()
        );

        UUID generationId = null;
        String generationStatus = null;
        if (request.isSaveToHistory() && request.getProjectId() != null && user != null) {
            try {
                CreateGenerationRequest create = new CreateGenerationRequest();
                create.setProjectId(request.getProjectId());
                create.setTitle(request.getFlowName());
                create.setJiraTicketId("PW-REC");
                create.setInstructionType("Playwright Recorder");
                create.setManualRequirement(elementBrief);
                create.setFrameworkOverride("TypeScript + Playwright");
                GenerationDetailDto saved = generationPipelineService.create(create, user);
                generationId = saved.getId();
                generationStatus = saved.getStatus();
            } catch (Exception ex) {
                log.warn("Could not persist Playwright generation: {}", ex.getMessage());
            }
        }

        return PlaywrightGenerateResponse.builder()
                .flowName(request.getFlowName())
                .targetUrl(request.getTargetUrl())
                .mode(aiGenerationService.modeLabel())
                .generationId(generationId)
                .generationStatus(generationStatus)
                .scenarios(scenarios)
                .artifacts(artifacts)
                .elementsUsed(elements)
                .build();
    }

    private RecordedElementDto fromChained(String getter, String getterArgs, String action, String actionArgs, int order) {
        RecordedElementDto el = new RecordedElementDto();
        el.setOrderIndex(order);
        el.setNotes("From Playwright codegen");
        el.setAction(normalizeAction(action));
        String g = getter.toLowerCase(Locale.ROOT);
        switch (g) {
            case "getbyrole" -> {
                el.setSelectorType("role");
                el.setSelector(extractFirstArg(getterArgs));
                Matcher nameM = Pattern.compile("name:\\s*['\"]([^'\"]+)['\"]").matcher(getterArgs);
                if (nameM.find()) el.setName(nameM.group(1));
            }
            case "getbylabel" -> {
                el.setSelectorType("label");
                el.setSelector(extractFirstArg(getterArgs));
                el.setName(extractFirstArg(getterArgs));
            }
            case "getbyplaceholder" -> {
                el.setSelectorType("placeholder");
                el.setSelector(extractFirstArg(getterArgs));
                el.setName(extractFirstArg(getterArgs));
            }
            case "getbytext" -> {
                el.setSelectorType("text");
                el.setSelector(extractFirstArg(getterArgs));
                el.setName(extractFirstArg(getterArgs));
            }
            case "getbytestid" -> {
                el.setSelectorType("testid");
                el.setSelector(extractFirstArg(getterArgs));
                el.setName(extractFirstArg(getterArgs));
            }
            default -> {
                el.setSelectorType("css");
                el.setSelector(extractFirstArg(getterArgs));
            }
        }
        if ("fill".equals(el.getAction()) || "select".equals(el.getAction()) || "press".equals(el.getAction())
                || "asserttext".equals(el.getAction())) {
            el.setValue(extractFirstArg(actionArgs));
        }
        if (el.getName() == null || el.getName().isBlank()) {
            el.setName(guessName(el.getSelector(), el.getAction()));
        }
        return el;
    }

    private RecordedElementDto fromDirect(String method, String args, int order) {
        RecordedElementDto el = new RecordedElementDto();
        el.setOrderIndex(order);
        el.setNotes("From Playwright codegen");
        el.setSelectorType("css");
        el.setAction(normalizeAction(method));
        List<String> a = extractArgs(args);
        el.setSelector(a.isEmpty() ? stripQuotes(args) : a.get(0));
        if (a.size() > 1) el.setValue(a.get(1));
        el.setName(guessName(el.getSelector(), el.getAction()));
        return el;
    }

    private String buildElementBrief(String flowName, String url, List<RecordedElementDto> elements) {
        StringBuilder sb = new StringBuilder();
        sb.append("Source: Playwright Recorder (element-driven)\n");
        sb.append("Flow: ").append(flowName).append('\n');
        sb.append("Target URL: ").append(url == null ? "" : url).append('\n');
        sb.append("Framework: TypeScript + Playwright\n");
        sb.append("Recorded elements / steps:\n");
        for (RecordedElementDto e : elements) {
            sb.append("- [").append(e.getOrderIndex()).append("] ")
                    .append(e.getName())
                    .append(" | type=").append(e.getSelectorType())
                    .append(" | selector=").append(e.getSelector())
                    .append(" | action=").append(e.getAction());
            if (e.getValue() != null && !e.getValue().isBlank()) {
                sb.append(" | value=").append(e.getValue());
            }
            sb.append('\n');
        }
        sb.append("Generate BDD scenarios and Playwright TypeScript tests using ONLY these elements.\n");
        return sb.toString();
    }

    private List<PlaywrightGenerateResponse.ScenarioOut> buildScenarios(String flowName, List<RecordedElementDto> elements) {
        StringBuilder steps = new StringBuilder();
        for (RecordedElementDto e : elements) {
            steps.append("  When user ").append(e.getAction()).append(" on \"").append(e.getName()).append("\"\n");
            if (e.getValue() != null && !e.getValue().isBlank()
                    && ("fill".equalsIgnoreCase(e.getAction()) || "select".equalsIgnoreCase(e.getAction()))) {
                steps.append("  And enters \"").append(e.getValue()).append("\"\n");
            }
        }
        steps.append("  Then the recorded flow completes successfully\n");

        return List.of(
                PlaywrightGenerateResponse.ScenarioOut.builder()
                        .code("PW-01")
                        .title(flowName + " — recorded happy path")
                        .scenarioType("Functional")
                        .description("End-to-end flow built from recorded Playwright elements")
                        .bddGherkin("Scenario: " + flowName + " recorded path\n" + steps)
                        .build(),
                PlaywrightGenerateResponse.ScenarioOut.builder()
                        .code("PW-02")
                        .title(flowName + " — elements visible")
                        .scenarioType("Validation")
                        .description("Each recorded locator is present before interaction")
                        .bddGherkin("Scenario: Recorded elements are visible\n  Given the page is loaded\n"
                                + elements.stream()
                                .map(e -> "  Then element \"" + e.getName() + "\" is visible\n")
                                .reduce("", String::concat))
                        .build()
        );
    }

    private String buildSpecFile(String flowName, String url, List<RecordedElementDto> elements) {
        String pageClass = toPascal(flowName) + "Page";
        StringBuilder sb = new StringBuilder();
        sb.append("import { test, expect } from '@playwright/test';\n");
        sb.append("import { ").append(pageClass).append(" } from '../pages/").append(pageClass).append("';\n\n");
        sb.append("test.describe('").append(escape(flowName)).append("', () => {\n");
        sb.append("  test('recorded flow', async ({ page }) => {\n");
        if (url != null && !url.isBlank() && !url.equals("https://")) {
            sb.append("    await page.goto('").append(escape(url)).append("');\n");
        }
        sb.append("    const pom = new ").append(pageClass).append("(page);\n");
        sb.append("    await pom.runRecordedFlow();\n");
        sb.append("  });\n");
        sb.append("});\n");
        return sb.toString();
    }

    private String buildPageObject(String flowName, List<RecordedElementDto> elements) {
        String pageClass = toPascal(flowName) + "Page";
        StringBuilder sb = new StringBuilder();
        sb.append("import { Page, Locator, expect } from '@playwright/test';\n\n");
        sb.append("/** AutoCase — generated from Playwright Recorder elements */\n");
        sb.append("export class ").append(pageClass).append(" {\n");
        sb.append("  constructor(private readonly page: Page) {}\n\n");

        for (RecordedElementDto e : elements) {
            String getter = toCamel(e.getName()) + "El";
            sb.append("  get ").append(getter).append("(): Locator {\n");
            sb.append("    return ").append(toLocatorExpr(e)).append(";\n");
            sb.append("  }\n\n");
        }

        sb.append("  async runRecordedFlow(): Promise<void> {\n");
        for (RecordedElementDto e : elements) {
            String getter = "this." + toCamel(e.getName()) + "El";
            String action = e.getAction() == null ? "click" : e.getAction().toLowerCase(Locale.ROOT);
            switch (action) {
                case "fill" -> sb.append("    await ").append(getter).append(".fill('")
                        .append(escape(nullToEmpty(e.getValue()))).append("');\n");
                case "select", "selectoption" -> sb.append("    await ").append(getter).append(".selectOption('")
                        .append(escape(nullToEmpty(e.getValue()))).append("');\n");
                case "check" -> sb.append("    await ").append(getter).append(".check();\n");
                case "hover" -> sb.append("    await ").append(getter).append(".hover();\n");
                case "assertvisible" -> sb.append("    await expect(").append(getter).append(").toBeVisible();\n");
                case "asserttext" -> sb.append("    await expect(").append(getter).append(").toContainText('")
                        .append(escape(nullToEmpty(e.getValue()))).append("');\n");
                case "press" -> sb.append("    await ").append(getter).append(".press('")
                        .append(escape(nullToEmpty(e.getValue()).isBlank() ? "Enter" : e.getValue())).append("');\n");
                default -> sb.append("    await ").append(getter).append(".click();\n");
            }
        }
        sb.append("  }\n");
        sb.append("}\n");
        return sb.toString();
    }

    private String buildFeatureFile(String flowName, String url,
                                    List<RecordedElementDto> elements,
                                    List<PlaywrightGenerateResponse.ScenarioOut> scenarios) {
        StringBuilder sb = new StringBuilder();
        sb.append("Feature: ").append(flowName).append('\n');
        if (url != null && !url.isBlank()) {
            sb.append("  # Target: ").append(url).append('\n');
        }
        sb.append('\n');
        for (PlaywrightGenerateResponse.ScenarioOut s : scenarios) {
            sb.append(s.getBddGherkin()).append("\n\n");
        }
        sb.append("  # Element map\n");
        for (RecordedElementDto e : elements) {
            sb.append("  # ").append(e.getOrderIndex()).append(". ").append(e.getName())
                    .append(" -> ").append(e.getSelectorType()).append(":").append(e.getSelector())
                    .append(" [").append(e.getAction()).append("]\n");
        }
        return sb.toString();
    }

    private String buildElementsJson(String url, List<RecordedElementDto> elements) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"targetUrl\": \"").append(escape(nullToEmpty(url))).append("\",\n  \"elements\": [\n");
        for (int i = 0; i < elements.size(); i++) {
            RecordedElementDto e = elements.get(i);
            sb.append("    {\n");
            sb.append("      \"name\": \"").append(escape(e.getName())).append("\",\n");
            sb.append("      \"selectorType\": \"").append(escape(e.getSelectorType())).append("\",\n");
            sb.append("      \"selector\": \"").append(escape(e.getSelector())).append("\",\n");
            sb.append("      \"action\": \"").append(escape(e.getAction())).append("\",\n");
            sb.append("      \"value\": \"").append(escape(nullToEmpty(e.getValue()))).append("\",\n");
            sb.append("      \"orderIndex\": ").append(e.getOrderIndex() == null ? i + 1 : e.getOrderIndex()).append("\n");
            sb.append("    }").append(i < elements.size() - 1 ? "," : "").append('\n');
        }
        sb.append("  ]\n}\n");
        return sb.toString();
    }

    private String toLocatorExpr(RecordedElementDto e) {
        String type = e.getSelectorType() == null ? "css" : e.getSelectorType().toLowerCase(Locale.ROOT);
        String sel = e.getSelector();
        return switch (type) {
            case "testid", "test-id", "data-testid" -> "this.page.getByTestId('" + escape(sel) + "')";
            case "role" -> {
                String role = sel;
                String name = e.getName();
                Matcher nameM = Pattern.compile("name:\\s*['\"]([^'\"]+)['\"]").matcher(sel);
                if (nameM.find()) {
                    name = nameM.group(1);
                }
                yield "this.page.getByRole('" + escape(role) + "', { name: '" + escape(name) + "' })";
            }
            case "text" -> "this.page.getByText('" + escape(sel) + "')";
            case "placeholder" -> "this.page.getByPlaceholder('" + escape(sel) + "')";
            case "label" -> "this.page.getByLabel('" + escape(sel) + "')";
            case "xpath" -> "this.page.locator('xpath=" + escape(sel) + "')";
            default -> "this.page.locator('" + escape(sel) + "')";
        };
    }

    private static String guessName(String selector, String action) {
        if (selector == null || selector.isBlank()) return action == null ? "element" : action + " target";
        String s = selector.replaceAll("[#.\\[\\]=\"']", " ").trim();
        if (s.length() > 40) s = s.substring(0, 40);
        return s.isBlank() ? "element" : s;
    }

    private static String normalizeAction(String a) {
        if (a == null) return "click";
        if (a.equalsIgnoreCase("selectOption")) return "select";
        if (a.equalsIgnoreCase("uncheck")) return "check";
        return a.toLowerCase(Locale.ROOT);
    }

    private static String extractFirstArg(String args) {
        List<String> list = extractArgs(args);
        return list.isEmpty() ? stripQuotes(args == null ? "" : args.trim()) : list.get(0);
    }

    private static List<String> extractArgs(String args) {
        List<String> out = new ArrayList<>();
        if (args == null) return out;
        Matcher m = Pattern.compile("['\"]([^'\"]*)['\"]").matcher(args);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    private static String stripQuotes(String s) {
        if (s == null) return "";
        String t = s.trim();
        if ((t.startsWith("'") && t.endsWith("'")) || (t.startsWith("\"") && t.endsWith("\""))) {
            return t.substring(1, t.length() - 1);
        }
        return t;
    }

    private static String slug(String name) {
        return name == null ? "flow" : name.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-|-$", "");
    }

    private static String toPascal(String name) {
        String[] parts = (name == null ? "Flow" : name).split("[^A-Za-z0-9]+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isBlank()) continue;
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.isEmpty() ? "Flow" : sb.toString();
    }

    private static String toCamel(String name) {
        String pascal = toPascal(name);
        return Character.toLowerCase(pascal.charAt(0)) + pascal.substring(1);
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\"");
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }
}
