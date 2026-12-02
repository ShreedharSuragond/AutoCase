package com.example.autocase.auth;

import com.example.autocase.common.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final OtpAuthService otpAuthService;

    @PostMapping("/auth/otp/request")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> requestOtp(
            @Valid @RequestBody OtpRequest request
    ) {
        try {
            return ResponseEntity.ok(ApiResponse.ok(otpAuthService.requestOtp(request), "Verification code sent"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/auth/otp/verify")
    public ResponseEntity<ApiResponse<UserDto>> verifyOtp(
            @Valid @RequestBody OtpVerifyRequest request,
            HttpServletResponse response
    ) {
        try {
            UserDto userDto = otpAuthService.verifyOtp(request, response);
            return ResponseEntity.ok(ApiResponse.ok(userDto, "Email verified — signed in"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error(ex.getMessage()));
        }
    }

    @PostMapping("/auth/register")
    public ResponseEntity<ApiResponse<UserDto>> register(@RequestBody(required = false) RegisterRequest ignored) {
        return ResponseEntity.status(HttpStatus.GONE)
                .body(ApiResponse.error("Password registration is disabled. Use email verification or Microsoft login."));
    }

    @PostMapping("/auth/login")
    public ResponseEntity<ApiResponse<UserDto>> login(@RequestBody(required = false) LoginRequest ignored) {
        return ResponseEntity.status(HttpStatus.GONE)
                .body(ApiResponse.error("Password login is disabled. Use email verification or Microsoft login."));
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<ApiResponse<String>> logout(HttpServletResponse response) {
        authService.logout(response);
        return ResponseEntity.ok(ApiResponse.ok("Logged out", "Session ended successfully"));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserDto>> getCurrentUser(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Unauthenticated"));
        }
        UserDto userDto = authService.getCurrentUser(principal);
        return ResponseEntity.ok(ApiResponse.ok(userDto));
    }

    @GetMapping("/me/permissions")
    public ResponseEntity<ApiResponse<Set<String>>> getCurrentUserPermissions(
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Unauthenticated"));
        }
        Set<String> permissions = authService.getCurrentUserPermissions(principal);
        return ResponseEntity.ok(ApiResponse.ok(permissions));
    }
}
