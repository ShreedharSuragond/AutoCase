package com.example.autocase.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * PENDING / DENIED users may only hit session endpoints until an admin approves.
 */
@Component
public class AccountAccessFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED_PREFIXES = Set.of(
            "/api/me",
            "/api/auth/logout",
            "/api/public/"
    );

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal principal) {
            String status = principal.getStatus();
            if (!AccessProvisioningService.STATUS_ACTIVE.equalsIgnoreCase(status)) {
                String path = request.getRequestURI();
                boolean allowed = ALLOWED_PREFIXES.stream().anyMatch(path::startsWith);
                if (!allowed) {
                    String safeStatus = status == null ? "" : status.replace("\"", "");
                    String message = AccessProvisioningService.STATUS_PENDING.equalsIgnoreCase(status)
                            ? "Your account is waiting for admin approval"
                            : "Your account is not active";
                    String body = "{\"success\":false,\"message\":\"" + message
                            + "\",\"data\":{\"status\":\"" + safeStatus + "\"}}";
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
                    response.getWriter().write(body);
                    return;
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
