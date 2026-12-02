package com.example.autocase.playwright;

import com.example.autocase.auth.UserPrincipal;
import com.example.autocase.common.ApiResponse;
import com.example.autocase.user.User;
import com.example.autocase.user.UserRepository;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/playwright")
@RequiredArgsConstructor
public class PlaywrightRecorderController {

    private final PlaywrightRecorderService playwrightRecorderService;
    private final UserRepository userRepository;

    @PostMapping("/parse-codegen")
    public ResponseEntity<ApiResponse<List<RecordedElementDto>>> parseCodegen(
            @RequestBody Map<String, String> body
    ) {
        String paste = body.getOrDefault("codegenPaste", body.getOrDefault("paste", ""));
        return ResponseEntity.ok(ApiResponse.ok(playwrightRecorderService.parseCodegen(paste)));
    }

    @PostMapping("/generate")
    public ResponseEntity<ApiResponse<PlaywrightGenerateResponse>> generate(
            @Valid @RequestBody PlaywrightGenerateRequest request,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        try {
            User user = userRepository.findById(principal.getId()).orElse(null);
            PlaywrightGenerateResponse result = playwrightRecorderService.generate(request, user);
            return ResponseEntity.ok(ApiResponse.ok(result, "Playwright tests generated from elements"));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error("Generation failed: " + ex.getMessage()));
        }
    }
}
