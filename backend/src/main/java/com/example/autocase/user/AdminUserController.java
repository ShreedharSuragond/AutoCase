package com.example.autocase.user;

import com.example.autocase.auth.AccessProvisioningService;
import com.example.autocase.auth.UserDto;
import com.example.autocase.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminUserController {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final AccessProvisioningService accessProvisioningService;

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('USER_ROLE_MANAGE')")
    public ResponseEntity<ApiResponse<List<UserDto>>> listUsers() {
        List<UserDto> users = userRepository.findAll().stream()
                .map(this::toDto)
                .collect(Collectors.toList());
        return ResponseEntity.ok(ApiResponse.ok(users));
    }

    @PutMapping("/users/{id}")
    @PreAuthorize("hasAuthority('USER_ROLE_MANAGE')")
    public ResponseEntity<ApiResponse<UserDto>> updateUser(
            @PathVariable UUID id,
            @RequestBody UpdateUserRequest request
    ) {
        User user = userRepository.findById(id).orElse(null);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error("User not found"));
        }

        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            String status = request.getStatus().trim().toUpperCase();
            if (!List.of("ACTIVE", "INACTIVE", "LOCKED", "PENDING_APPROVAL", "DENIED").contains(status)) {
                return ResponseEntity.badRequest().body(ApiResponse.error("Invalid status"));
            }
            user.setStatus(status);
        }

        if (request.getTeam() != null && !request.getTeam().isBlank()) {
            user.setTeam(request.getTeam().trim());
        }

        if (request.getRole() != null && !request.getRole().isBlank()) {
            Role role = roleRepository.findByName(request.getRole().trim()).orElse(null);
            if (role == null) {
                return ResponseEntity.badRequest().body(ApiResponse.error("Role not found: " + request.getRole()));
            }
            user.setRoles(new HashSet<>(List.of(role)));
        }

        return ResponseEntity.ok(ApiResponse.ok(toDto(userRepository.save(user)), "User updated"));
    }

    @PostMapping("/users/{id}/approve")
    @PreAuthorize("hasAuthority('USER_ROLE_MANAGE')")
    public ResponseEntity<ApiResponse<UserDto>> approveUser(
            @PathVariable UUID id,
            @RequestBody(required = false) UpdateUserRequest request
    ) {
        try {
            String role = request != null ? request.getRole() : null;
            User user = accessProvisioningService.approve(id, role);
            return ResponseEntity.ok(ApiResponse.ok(toDto(user), "User approved"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/users/{id}/deny")
    @PreAuthorize("hasAuthority('USER_ROLE_MANAGE')")
    public ResponseEntity<ApiResponse<UserDto>> denyUser(@PathVariable UUID id) {
        try {
            User user = accessProvisioningService.deny(id);
            return ResponseEntity.ok(ApiResponse.ok(toDto(user), "User denied"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        }
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('USER_ROLE_MANAGE')")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> listRoles() {
        List<Map<String, Object>> roles = roleRepository.findAll().stream()
                .map(r -> Map.<String, Object>of(
                        "id", r.getId(),
                        "name", r.getName(),
                        "description", r.getDescription() != null ? r.getDescription() : "",
                        "permissions", r.getPermissions().stream().map(Permission::getName).sorted().toList()
                ))
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(roles));
    }

    private UserDto toDto(User user) {
        return UserDto.builder()
                .id(user.getId())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .team(user.getTeam())
                .status(user.getStatus())
                .roles(user.getRoles().stream().map(Role::getName).toList())
                .permissions(user.getRoles().stream()
                        .flatMap(r -> r.getPermissions().stream())
                        .map(Permission::getName)
                        .collect(Collectors.toSet()))
                .lastLoginAt(user.getLastLoginAt())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
