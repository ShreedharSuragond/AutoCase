package com.example.autocase.auth;

import com.example.autocase.notification.EmailNotificationService;
import com.example.autocase.notification.Notification;
import com.example.autocase.notification.NotificationRepository;
import com.example.autocase.user.Role;
import com.example.autocase.user.RoleRepository;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccessProvisioningService {

    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_PENDING = "PENDING_APPROVAL";
    public static final String STATUS_DENIED = "DENIED";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final NotificationRepository notificationRepository;
    private final EmailNotificationService emailNotificationService;

    @Value("${autocase.admin.email:admin@autocase.ai}")
    private String adminEmail;

    @Transactional
    public User provisionOrLoad(String rawEmail, String fullName, String teamHint) {
        return provisionOrLoad(rawEmail, fullName, teamHint, null);
    }

    /**
     * @param passwordHash optional BCrypt hash from the OTP challenge; used for new accounts
     *                     and to refresh password on existing accounts when provided.
     */
    @Transactional
    public User provisionOrLoad(String rawEmail, String fullName, String teamHint, String passwordHash) {
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        boolean isBootstrapAdmin = email.equalsIgnoreCase(adminEmail.trim());

        User existing = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (existing != null) {
            if (STATUS_DENIED.equalsIgnoreCase(existing.getStatus())) {
                throw new IllegalArgumentException(
                        "Access denied by an administrator. Contact your AutoCase admin.");
            }
            if (isBootstrapAdmin && !STATUS_ACTIVE.equalsIgnoreCase(existing.getStatus())) {
                existing.setStatus(STATUS_ACTIVE);
                ensureSuperAdmin(existing);
            }
            if (passwordHash != null && !passwordHash.isBlank()) {
                existing.setPassword(passwordHash);
            }
            existing.setLastLoginAt(LocalDateTime.now());
            return userRepository.save(existing);
        }

        Role role = isBootstrapAdmin
                ? roleRepository.findByName("ROLE_SUPER_ADMIN")
                    .orElseThrow(() -> new IllegalStateException("ROLE_SUPER_ADMIN missing"))
                : roleRepository.findByName("ROLE_DEVELOPER_QA")
                    .orElseThrow(() -> new IllegalStateException("ROLE_DEVELOPER_QA missing"));

        String name = (fullName != null && !fullName.isBlank())
                ? fullName.trim()
                : email.substring(0, Math.max(1, email.indexOf('@')));

        String encodedPassword = (passwordHash != null && !passwordHash.isBlank())
                ? passwordHash
                : passwordEncoder.encode(UUID.randomUUID().toString());

        User created = User.builder()
                .email(email)
                .fullName(name)
                .password(encodedPassword)
                .team(isBootstrapAdmin
                        ? "Platform Administration"
                        : (teamHint != null && !teamHint.isBlank() ? teamHint : "Verified Users"))
                .status(isBootstrapAdmin ? STATUS_ACTIVE : STATUS_PENDING)
                .roles(new HashSet<>(Set.of(role)))
                .lastLoginAt(LocalDateTime.now())
                .build();

        User saved = userRepository.save(created);
        if (!isBootstrapAdmin) {
            notifyAdminsOfAccessRequest(saved);
        }
        return saved;
    }

    @Transactional
    public void notifyAdminsOfAccessRequest(User requester) {
        List<User> admins = userRepository.findAll().stream()
                .filter(u -> STATUS_ACTIVE.equalsIgnoreCase(u.getStatus()))
                .filter(u -> u.getRoles().stream().anyMatch(r ->
                        "ROLE_SUPER_ADMIN".equals(r.getName()) || "ROLE_ADMIN".equals(r.getName())
                                || (r.getPermissions() != null && r.getPermissions().stream()
                                .anyMatch(p -> "USER_ROLE_MANAGE".equals(p.getName())))))
                .toList();

        String title = "Access request: " + requester.getFullName();
        String message = requester.getFullName() + " (" + requester.getEmail()
                + ") requested access to AutoCase. Approve or deny in Admin → Users.";

        if (admins.isEmpty()) {
            log.warn("No admin users to notify for access request from {}", requester.getEmail());
            return;
        }

        for (User admin : admins) {
            notificationRepository.save(Notification.builder()
                    .userEmail(admin.getEmail())
                    .title(title)
                    .message(message)
                    .type("WARNING")
                    .link("/?section=admin-users")
                    .isRead(false)
                    .build());
            emailNotificationService.sendIfEnabled(
                    admin.getEmail(),
                    "[AutoCase] Access request from " + requester.getEmail(),
                    message + "\n\nOpen Admin → Users to approve."
            );
        }
        log.info("Notified {} admin(s) about access request from {}", admins.size(), requester.getEmail());
    }

    @Transactional
    public User approve(UUID userId, String roleName) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        if (roleName != null && !roleName.isBlank()) {
            Role role = roleRepository.findByName(roleName.trim())
                    .orElseThrow(() -> new IllegalArgumentException("Role not found: " + roleName));
            user.setRoles(new HashSet<>(Set.of(role)));
        }
        user.setStatus(STATUS_ACTIVE);
        User saved = userRepository.save(user);
        notificationRepository.save(Notification.builder()
                .userEmail(saved.getEmail())
                .title("Access approved")
                .message("An administrator approved your AutoCase access. You can use the platform now.")
                .type("SUCCESS")
                .link("/")
                .isRead(false)
                .build());
        emailNotificationService.sendIfEnabled(
                saved.getEmail(),
                "[AutoCase] Access approved",
                "Your AutoCase access was approved. Sign in again if your session was waiting."
        );
        return saved;
    }

    @Transactional
    public User deny(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        user.setStatus(STATUS_DENIED);
        User saved = userRepository.save(user);
        notificationRepository.save(Notification.builder()
                .userEmail(saved.getEmail())
                .title("Access denied")
                .message("An administrator denied your AutoCase access request.")
                .type("ALERT")
                .isRead(false)
                .build());
        return saved;
    }

    private void ensureSuperAdmin(User user) {
        Role role = roleRepository.findByName("ROLE_SUPER_ADMIN")
                .orElseThrow(() -> new IllegalStateException("ROLE_SUPER_ADMIN missing"));
        user.setRoles(new HashSet<>(Set.of(role)));
    }

    public boolean isUsable(String status) {
        return STATUS_ACTIVE.equalsIgnoreCase(status);
    }

    public boolean canHoldSession(String status) {
        return STATUS_ACTIVE.equalsIgnoreCase(status)
                || STATUS_PENDING.equalsIgnoreCase(status)
                || STATUS_DENIED.equalsIgnoreCase(status);
    }
}
