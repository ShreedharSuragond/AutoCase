package com.example.autocase.common;

import com.example.autocase.auth.AccessProvisioningService;
import com.example.autocase.automation.*;
import com.example.autocase.project.Project;
import com.example.autocase.project.ProjectRepository;
import com.example.autocase.user.Permission;
import com.example.autocase.user.PermissionRepository;
import com.example.autocase.user.Role;
import com.example.autocase.user.RoleRepository;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ProjectRepository projectRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final TestScenarioRepository testScenarioRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final ValidationRunRepository validationRunRepository;
    private final GitDeliveryRepository gitDeliveryRepository;

    @Value("${autocase.admin.email:admin@autocase.ai}")
    private String adminEmail;

    @Value("${autocase.admin.name:AutoCase Admin}")
    private String adminName;

    @Override
    @Transactional
    public void run(String... args) {
        initPermissionsAndRoles();
        initBootstrapAdmin();
        migrateLegacyHealthtechProjects();
        initOriginalProjects();
    }

    /** Creates the platform admin who approves new user access requests. */
    private void initBootstrapAdmin() {
        String email = adminEmail == null || adminEmail.isBlank() ? "admin@autocase.ai" : adminEmail.trim().toLowerCase(Locale.ROOT);
        Role superAdmin = roleRepository.findByName("ROLE_SUPER_ADMIN").orElse(null);
        if (superAdmin == null) return;

        userRepository.findByEmailIgnoreCase(email).ifPresentOrElse(existing -> {
            existing.setStatus(AccessProvisioningService.STATUS_ACTIVE);
            existing.setRoles(new HashSet<>(Set.of(superAdmin)));
            userRepository.save(existing);
            log.info("Bootstrap admin ready: {} (sign in with email OTP or Microsoft)", email);
        }, () -> {
            User admin = User.builder()
                    .email(email)
                    .fullName(adminName == null || adminName.isBlank() ? "AutoCase Admin" : adminName.trim())
                    .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                    .team("Platform Administration")
                    .status(AccessProvisioningService.STATUS_ACTIVE)
                    .roles(Set.of(superAdmin))
                    .build();
            userRepository.save(admin);
            log.info("Seeded bootstrap admin: {} — use email verification OTP to sign in", email);
        });
    }

    /** Replace old healthtech demo projects with original AutoCase A→B pairs. */
    private void migrateLegacyHealthtechProjects() {
        List<Project> legacy = projectRepository.findAll().stream()
                .filter(p -> {
                    String blob = String.join(" ",
                            nullToEmpty(p.getName()),
                            nullToEmpty(p.getProjectKey()),
                            nullToEmpty(p.getDefaultRepoUrl()),
                            nullToEmpty(p.getSourceRepoUrl()),
                            nullToEmpty(p.getAutomationRepoUrl()),
                            nullToEmpty(p.getDescription()));
                    return blob.toLowerCase(Locale.ROOT).contains("healthtech")
                            || blob.toLowerCase(Locale.ROOT).contains("provider")
                            || Set.of("PROV", "PAY", "AUTH").contains(p.getProjectKey().toUpperCase(Locale.ROOT));
                })
                .toList();
        if (legacy.isEmpty()) {
            return;
        }
        for (Project p : legacy) {
            List<GenerationRequest> gens = generationRequestRepository.findAll().stream()
                    .filter(g -> g.getProject() != null && g.getProject().getId().equals(p.getId()))
                    .toList();
            for (GenerationRequest g : gens) {
                UUID gid = g.getId();
                validationRunRepository.findAll().stream()
                        .filter(v -> v.getGenerationRequest() != null && gid.equals(v.getGenerationRequest().getId()))
                        .forEach(validationRunRepository::delete);
                gitDeliveryRepository.findAll().stream()
                        .filter(d -> d.getGenerationRequest() != null && gid.equals(d.getGenerationRequest().getId()))
                        .forEach(gitDeliveryRepository::delete);
                generatedArtifactRepository.findByGenerationRequestId(gid)
                        .forEach(generatedArtifactRepository::delete);
                testScenarioRepository.findByGenerationRequestIdOrderByOrderIndexAsc(gid)
                        .forEach(testScenarioRepository::delete);
                generationRequestRepository.delete(g);
            }
            projectRepository.delete(p);
        }
        log.info("Removed {} legacy healthtech/demo project(s); original AutoCase projects will be seeded", legacy.size());
    }

    private void initPermissionsAndRoles() {
        String[] permissionNames = {
                "DASHBOARD_VIEW",
                "PROJECT_CREATE_MANAGE",
                "SCENARIO_GENERATE",
                "CODE_GENERATE",
                "VALIDATE_EXECUTE",
                "CODE_REVIEW_APPROVE",
                "GIT_DELIVER",
                "USER_ROLE_MANAGE",
                "SYSTEM_SETTINGS_MANAGE",
                "ORGANIZATION_ANALYTICS_VIEW",
                "AUDIT_VIEW"
        };

        Map<String, Permission> permissionMap = new HashMap<>();
        for (String pName : permissionNames) {
            Permission permission = permissionRepository.findByName(pName)
                    .orElseGet(() -> permissionRepository.save(
                            Permission.builder()
                                    .name(pName)
                                    .description("Grants capability: " + pName)
                                    .build()
                    ));
            permissionMap.put(pName, permission);
        }

        createRoleIfNotExists("ROLE_SUPER_ADMIN", "Super Administrator with global access",
                new HashSet<>(permissionMap.values()));
        createRoleIfNotExists("ROLE_ADMIN", "Organization administrator",
                Set.of(
                        permissionMap.get("DASHBOARD_VIEW"),
                        permissionMap.get("PROJECT_CREATE_MANAGE"),
                        permissionMap.get("USER_ROLE_MANAGE"),
                        permissionMap.get("ORGANIZATION_ANALYTICS_VIEW"),
                        permissionMap.get("AUDIT_VIEW"),
                        permissionMap.get("SYSTEM_SETTINGS_MANAGE")
                ));
        createRoleIfNotExists("ROLE_DEVELOPER_QA", "Developer / QA engineer",
                Set.of(
                        permissionMap.get("DASHBOARD_VIEW"),
                        permissionMap.get("PROJECT_CREATE_MANAGE"),
                        permissionMap.get("SCENARIO_GENERATE"),
                        permissionMap.get("CODE_GENERATE"),
                        permissionMap.get("VALIDATE_EXECUTE"),
                        permissionMap.get("CODE_REVIEW_APPROVE"),
                        permissionMap.get("GIT_DELIVER")
                ));
        createRoleIfNotExists("ROLE_VIEWER", "Read-only viewer",
                Set.of(permissionMap.get("DASHBOARD_VIEW"), permissionMap.get("ORGANIZATION_ANALYTICS_VIEW")));
    }

    private void createRoleIfNotExists(String name, String description, Set<Permission> perms) {
        if (roleRepository.findByName(name).isEmpty()) {
            Role role = Role.builder()
                    .name(name)
                    .description(description)
                    .permissions(perms)
                    .build();
            roleRepository.save(role);
            log.info("Initialized role: {}", name);
        }
    }

    private void initOriginalProjects() {
        if (projectRepository.count() > 0) {
            return;
        }

        projectRepository.save(Project.builder()
                .name("AutoCase Web")
                .projectKey("ACWEB")
                .description("Analyze autocase-web (A); deliver UI tests to autocase-web-automation (B)")
                .sourceRepoUrl("https://gitlab.com/autocase/autocase-web.git")
                .sourceBranch("main")
                .sourceGitlabProjectId("autocase/autocase-web")
                .defaultRepoUrl("https://gitlab.com/autocase/autocase-web-automation.git")
                .automationRepoUrl("https://gitlab.com/autocase/autocase-web-automation.git")
                .automationGitlabProjectId("autocase/autocase-web-automation")
                .defaultBranch("main")
                .framework("Java + Selenium + Cucumber + POM")
                .owner(null)
                .build());

        projectRepository.save(Project.builder()
                .name("AutoCase API")
                .projectKey("ACAPI")
                .description("Analyze autocase-api (A); deliver API tests to autocase-api-tests (B)")
                .sourceRepoUrl("https://gitlab.com/autocase/autocase-api.git")
                .sourceBranch("main")
                .sourceGitlabProjectId("autocase/autocase-api")
                .defaultRepoUrl("https://gitlab.com/autocase/autocase-api-tests.git")
                .automationRepoUrl("https://gitlab.com/autocase/autocase-api-tests.git")
                .automationGitlabProjectId("autocase/autocase-api-tests")
                .defaultBranch("main")
                .framework("TypeScript + Playwright")
                .owner(null)
                .build());

        projectRepository.save(Project.builder()
                .name("AutoCase Integrations")
                .projectKey("ACINT")
                .description("Analyze autocase-integrations (A); deliver suites to autocase-integrations-automation (B)")
                .sourceRepoUrl("https://gitlab.com/autocase/autocase-integrations.git")
                .sourceBranch("main")
                .sourceGitlabProjectId("autocase/autocase-integrations")
                .defaultRepoUrl("https://gitlab.com/autocase/autocase-integrations-automation.git")
                .automationRepoUrl("https://gitlab.com/autocase/autocase-integrations-automation.git")
                .automationGitlabProjectId("autocase/autocase-integrations-automation")
                .defaultBranch("main")
                .framework("Java + Selenium")
                .owner(null)
                .build());

        log.info("Seeded original AutoCase projects: ACWEB, ACAPI, ACINT (users created via email OTP or Microsoft login)");
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
