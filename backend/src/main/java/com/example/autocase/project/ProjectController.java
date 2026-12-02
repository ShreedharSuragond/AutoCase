package com.example.autocase.project;

import com.example.autocase.auth.UserPrincipal;
import com.example.autocase.common.ApiResponse;
import com.example.autocase.integration.SourceCommitAnalyzer;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final SourceCommitAnalyzer sourceCommitAnalyzer;

    @GetMapping
    public ResponseEntity<ApiResponse<List<ProjectDto>>> listProjects() {
        List<ProjectDto> projects = projectRepository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::toDto)
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(projects));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ProjectDto>> getProject(@PathVariable UUID id) {
        return projectRepository.findById(id)
                .map(p -> ResponseEntity.ok(ApiResponse.ok(toDto(p))))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(ApiResponse.error("Project not found")));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ProjectDto>> createProject(
            @Valid @RequestBody CreateProjectRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Authentication required"));
        }

        String key = request.getProjectKey().trim().toUpperCase();
        if (projectRepository.findByProjectKeyIgnoreCase(key).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(ApiResponse.error("Project key already exists: " + key));
        }

        User owner = userRepository.findById(principal.getId()).orElse(null);
        String automation = firstNonBlank(
                request.getAutomationRepoUrl(),
                request.getDefaultRepoUrl(),
                "https://gitlab.com/autocase/autocase-web-automation.git"
        );
        String source = firstNonBlank(
                request.getSourceRepoUrl(),
                "https://gitlab.com/autocase/autocase-web.git"
        );

        Project project = Project.builder()
                .name(request.getName().trim())
                .projectKey(key)
                .description(request.getDescription())
                .defaultRepoUrl(automation)
                .automationRepoUrl(automation)
                .defaultBranch(firstNonBlank(request.getDefaultBranch(), "main"))
                .automationFolder(firstNonBlank(request.getAutomationFolder(), "src/test"))
                .sourceRepoUrl(source)
                .sourceBranch(firstNonBlank(request.getSourceBranch(), "main"))
                .automationGitlabProjectId(blankToNull(request.getAutomationGitlabProjectId()))
                .sourceGitlabProjectId(blankToNull(request.getSourceGitlabProjectId()))
                .gitProvider(firstNonBlank(request.getGitProvider(), "AUTO"))
                .framework(firstNonBlank(request.getFramework(), "Java + Selenium + Cucumber + POM"))
                .owner(owner)
                .build();

        Project saved = projectRepository.save(project);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(toDto(saved), "Project created"));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<ProjectDto>> updateProject(
            @PathVariable UUID id,
            @Valid @RequestBody CreateProjectRequest request
    ) {
        Project project = projectRepository.findById(id).orElse(null);
        if (project == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("Project not found"));
        }

        String key = request.getProjectKey().trim().toUpperCase();
        projectRepository.findByProjectKeyIgnoreCase(key).ifPresent(existing -> {
            if (!existing.getId().equals(id)) {
                throw new IllegalArgumentException("Project key already exists: " + key);
            }
        });

        try {
            project.setName(request.getName().trim());
            project.setProjectKey(key);
            project.setDescription(request.getDescription());

            String automation = firstNonBlank(request.getAutomationRepoUrl(), request.getDefaultRepoUrl());
            if (automation != null) {
                project.setAutomationRepoUrl(automation);
                project.setDefaultRepoUrl(automation);
            }
            if (blankToNull(request.getDefaultBranch()) != null) {
                project.setDefaultBranch(request.getDefaultBranch().trim());
            }
            if (blankToNull(request.getAutomationFolder()) != null) {
                project.setAutomationFolder(request.getAutomationFolder().trim());
            }
            if (blankToNull(request.getSourceRepoUrl()) != null) {
                project.setSourceRepoUrl(request.getSourceRepoUrl().trim());
            }
            if (blankToNull(request.getSourceBranch()) != null) {
                project.setSourceBranch(request.getSourceBranch().trim());
            }
            if (request.getAutomationGitlabProjectId() != null) {
                project.setAutomationGitlabProjectId(blankToNull(request.getAutomationGitlabProjectId()));
            }
            if (request.getSourceGitlabProjectId() != null) {
                project.setSourceGitlabProjectId(blankToNull(request.getSourceGitlabProjectId()));
            }
            if (blankToNull(request.getFramework()) != null) {
                project.setFramework(request.getFramework().trim());
            }
            if (blankToNull(request.getGitProvider()) != null) {
                project.setGitProvider(request.getGitProvider().trim().toUpperCase());
            }
            return ResponseEntity.ok(ApiResponse.ok(toDto(projectRepository.save(project)), "Project updated"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiResponse.error(ex.getMessage()));
        }
    }

    /**
     * Import selected GitHub repos as AutoCase projects (source A = chosen repo,
     * automation B = {repo}-automation by default).
     */
    @PostMapping("/import-github")
    public ResponseEntity<ApiResponse<List<ProjectDto>>> importGithub(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error("Authentication required"));
        }
        User owner = userRepository.findById(principal.getId()).orElse(null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> repos = body.get("repos") instanceof List<?> list
                ? (List<Map<String, Object>>) list
                : List.of();
        if (repos.isEmpty()) {
            return ResponseEntity.badRequest().body(ApiResponse.error("Select at least one GitHub repository"));
        }

        List<ProjectDto> created = new ArrayList<>();
        for (Map<String, Object> repo : repos) {
            String name = String.valueOf(repo.getOrDefault("name", "repo"));
            String fullName = String.valueOf(repo.getOrDefault("fullName", name));
            String url = String.valueOf(repo.getOrDefault("url", ""));
            String branch = firstNonBlank(
                    stringOrNull(repo.get("branch")),
                    stringOrNull(repo.get("defaultBranch")),
                    "main"
            );
            String folder = firstNonBlank(
                    stringOrNull(repo.get("folder")),
                    stringOrNull(repo.get("automationFolder")),
                    "src/test"
            );
            String description = String.valueOf(repo.getOrDefault("description", ""));
            if (url.isBlank() || "null".equals(url)) continue;

            String key = deriveKey(name);
            if (projectRepository.findByProjectKeyIgnoreCase(key).isPresent()) {
                key = deriveKey(fullName.replace('/', '-'));
            }
            if (projectRepository.findByProjectKeyIgnoreCase(key).isPresent()) {
                continue;
            }

            String automationUrl = url.replaceAll("\\.git$", "") + "-automation.git";
            if (url.endsWith(".git")) {
                automationUrl = url.substring(0, url.length() - 4) + "-automation.git";
            }

            Project project = Project.builder()
                    .name(name)
                    .projectKey(key)
                    .description(description == null || description.isBlank() || "null".equals(description)
                            ? "Imported from GitHub " + fullName
                            : description)
                    .sourceRepoUrl(url)
                    .sourceBranch(branch)
                    .sourceGitlabProjectId(fullName)
                    .defaultRepoUrl(automationUrl)
                    .automationRepoUrl(automationUrl)
                    .automationGitlabProjectId(fullName + "-automation")
                    .defaultBranch(branch)
                    .automationFolder(folder)
                    .gitProvider("GITHUB")
                    .framework("Java + Selenium + Cucumber + POM")
                    .owner(owner)
                    .build();
            created.add(toDto(projectRepository.save(project)));
        }

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(created, "Imported " + created.size() + " GitHub project(s)"));
    }

    private static String deriveKey(String name) {
        String cleaned = name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (cleaned.length() < 2) cleaned = "GH" + cleaned;
        return cleaned.substring(0, Math.min(20, cleaned.length()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteProject(@PathVariable UUID id) {
        if (!projectRepository.existsById(id)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("Project not found"));
        }
        projectRepository.deleteById(id);
        return ResponseEntity.ok(ApiResponse.ok(null, "Project deleted"));
    }

    /** Preview latest / given commit on source repo A (demo or live). */
    @GetMapping("/{id}/source-commits/latest")
    public ResponseEntity<ApiResponse<Map<String, Object>>> latestSourceCommit(@PathVariable UUID id) {
        Project project = projectRepository.findById(id).orElse(null);
        if (project == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("Project not found"));
        }
        return ResponseEntity.ok(ApiResponse.ok(sourceCommitAnalyzer.fetchLatestCommit(project)));
    }

    @GetMapping("/{id}/source-commits/{sha}/diff")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sourceCommitDiff(
            @PathVariable UUID id,
            @PathVariable String sha
    ) {
        Project project = projectRepository.findById(id).orElse(null);
        if (project == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("Project not found"));
        }
        return ResponseEntity.ok(ApiResponse.ok(sourceCommitAnalyzer.fetchCommitDiff(project, sha)));
    }

    private ProjectDto toDto(Project project) {
        String automation = project.resolveAutomationRepoUrl();
        return ProjectDto.builder()
                .id(project.getId())
                .name(project.getName())
                .projectKey(project.getProjectKey())
                .description(project.getDescription())
                .defaultRepoUrl(automation)
                .defaultBranch(project.resolveAutomationBranch())
                .sourceRepoUrl(project.resolveSourceRepoUrl())
                .sourceBranch(project.resolveSourceBranch())
                .automationRepoUrl(automation)
                .automationFolder(project.resolveAutomationFolder())
                .automationGitlabProjectId(project.getAutomationGitlabProjectId())
                .sourceGitlabProjectId(project.getSourceGitlabProjectId())
                .gitProvider(project.resolveGitProvider())
                .framework(project.getFramework())
                .ownerEmail(project.getOwner() != null ? project.getOwner().getEmail() : null)
                .createdAt(project.getCreatedAt())
                .build();
    }

    private static String stringOrNull(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        return s;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return null;
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return null;
    }
}
