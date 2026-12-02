package com.example.autocase.auth;

import com.example.autocase.notification.EmailNotificationService;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class OtpAuthService {

    private static final int OTP_LENGTH = 6;
    private static final int OTP_TTL_MINUTES = 10;
    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_REQUESTS_PER_HOUR = 8;

    private final OtpChallengeRepository otpChallengeRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final EmailNotificationService emailNotificationService;
    private final AuthService authService;
    private final AccessProvisioningService accessProvisioningService;
    private final SecureRandom secureRandom = new SecureRandom();

    @Transactional
    public Map<String, Object> requestOtp(OtpRequest request) {
        String email = normalizeEmail(request.getEmail());
        String password = request.getPassword() == null ? "" : request.getPassword();
        if (email.isBlank() || !email.contains("@")) {
            throw new IllegalArgumentException("Enter a valid email address");
        }
        if (password.length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters");
        }

        User existing = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (existing != null) {
            if (AccessProvisioningService.STATUS_DENIED.equalsIgnoreCase(existing.getStatus())) {
                throw new IllegalArgumentException("Access denied by an administrator. Contact your AutoCase admin.");
            }
            boolean passwordOk = existing.getPassword() != null
                    && passwordEncoder.matches(password, existing.getPassword());
            // Wrong password: still allow OTP — owning the inbox lets them set/reset the password.
            if (!passwordOk) {
                log.info("Password mismatch for {} — continuing with email verification to set password", email);
            }
        }

        LocalDateTime oneHourAgo = LocalDateTime.now().minusHours(1);
        long recent = otpChallengeRepository.countByEmailIgnoreCaseAndCreatedAtAfter(email, oneHourAgo);
        if (recent >= MAX_REQUESTS_PER_HOUR) {
            throw new IllegalArgumentException("Too many verification codes requested. Try again later.");
        }

        otpChallengeRepository.consumeAllForEmail(email);

        String code = generateCode();
        OtpChallenge challenge = OtpChallenge.builder()
                .email(email)
                .codeHash(passwordEncoder.encode(code))
                .passwordHash(passwordEncoder.encode(password))
                .expiresAt(LocalDateTime.now().plusMinutes(OTP_TTL_MINUTES))
                .fullName(blankToNull(request.getFullName()))
                .build();
        otpChallengeRepository.save(challenge);

        boolean emailed = emailNotificationService.sendVerificationCode(email, code);
        if (!emailed) {
            log.error(
                    "Failed to email verification code to {} — configure AUTOCASE_MAIL_ENABLED + SPRING_MAIL_*",
                    email
            );
            throw new IllegalArgumentException(
                    "We could not send a verification email right now. Please try again shortly."
            );
        }
        log.info("Verification code emailed to {}", email);

        Map<String, Object> result = new HashMap<>();
        result.put("email", email);
        result.put("expiresInMinutes", OTP_TTL_MINUTES);
        result.put("emailSent", true);
        result.put("isNewAccount", existing == null);
        result.put("message", "Verification code sent to " + email + ". Check your inbox (and spam).");
        return result;
    }

    @Transactional
    public UserDto verifyOtp(OtpVerifyRequest request, HttpServletResponse response) {
        String email = normalizeEmail(request.getEmail());
        String code = request.getCode() == null ? "" : request.getCode().trim();

        OtpChallenge challenge = otpChallengeRepository
                .findFirstByEmailIgnoreCaseAndConsumedFalseOrderByCreatedAtDesc(email)
                .orElseThrow(() -> new IllegalArgumentException("No active verification code. Request a new one."));

        if (challenge.getExpiresAt().isBefore(LocalDateTime.now())) {
            challenge.setConsumed(true);
            otpChallengeRepository.save(challenge);
            throw new IllegalArgumentException("Verification code expired. Request a new one.");
        }

        if (challenge.getAttempts() >= MAX_ATTEMPTS) {
            challenge.setConsumed(true);
            otpChallengeRepository.save(challenge);
            throw new IllegalArgumentException("Too many incorrect attempts. Request a new code.");
        }

        if (!passwordEncoder.matches(code, challenge.getCodeHash())) {
            challenge.setAttempts(challenge.getAttempts() + 1);
            otpChallengeRepository.save(challenge);
            throw new IllegalArgumentException("Invalid verification code");
        }

        challenge.setConsumed(true);
        otpChallengeRepository.save(challenge);
        otpChallengeRepository.consumeAllForEmail(email);

        User user = accessProvisioningService.provisionOrLoad(
                email,
                challenge.getFullName(),
                "Verified Users",
                challenge.getPasswordHash()
        );
        issueSession(user, response);
        return authService.toDto(user);
    }

    private void issueSession(User user, HttpServletResponse response) {
        UserPrincipal principal = UserPrincipal.create(user);
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities());
        String jwt = tokenProvider.generateToken(authentication);
        ResponseCookie cookie = tokenProvider.generateJwtCookie(jwt);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private String generateCode() {
        int bound = (int) Math.pow(10, OTP_LENGTH);
        int value = secureRandom.nextInt(bound / 10, bound);
        return String.valueOf(value);
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim();
    }
}
