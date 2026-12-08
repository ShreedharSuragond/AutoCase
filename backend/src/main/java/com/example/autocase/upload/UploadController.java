package com.example.autocase.upload;

import com.example.autocase.ai.AiGenerationService;
import com.example.autocase.auth.UserPrincipal;
import com.example.autocase.common.ApiResponse;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/uploads")
@RequiredArgsConstructor
public class UploadController {

    private static final Set<String> ALLOWED = Set.of(
            "screenshot", "video", "existing-tests", "api-doc", "other"
    );

    private final UploadStorageService uploadStorageService;
    private final AiGenerationService aiGenerationService;

    @PostMapping
    public ResponseEntity<ApiResponse<UploadDto>> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "category", defaultValue = "other") String category,
            @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error("Authentication required"));
        }
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(ApiResponse.error("File is required"));
        }

        String normalized = category == null ? "other" : category.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED.contains(normalized)) {
            return ResponseEntity.badRequest().body(ApiResponse.error("Unsupported upload category"));
        }

        long maxBytes = "video".equals(normalized) ? 100L * 1024 * 1024 : 20L * 1024 * 1024;
        if (file.getSize() > maxBytes) {
            return ResponseEntity.badRequest().body(ApiResponse.error(
                    "File exceeds limit (" + ("video".equals(normalized) ? "100MB" : "20MB") + ")"
            ));
        }

        try {
            UploadStorageService.StoredFile stored = uploadStorageService.store(
                    file, normalized, principal.getEmail());

            String visionNotes = "";
            String ct = file.getContentType() != null ? file.getContentType() : "";
            if ("screenshot".equals(normalized) || ct.startsWith("image/")) {
                visionNotes = aiGenerationService.describeScreenshot(
                        file.getBytes(), ct, stored.fileName());
            }

            String message = "File stored.";
            if (visionNotes != null && !visionNotes.isBlank()) {
                message = "File stored. Vision notes attached for generation context.";
            } else if ("screenshot".equals(normalized)) {
                message = "File stored. Set AUTOCASE_AI_PROVIDER=openai + API key for screenshot vision.";
            }

            UploadDto dto = UploadDto.builder()
                    .id(stored.id())
                    .fileName(stored.fileName())
                    .contentType(stored.contentType())
                    .sizeBytes(stored.sizeBytes())
                    .category(stored.category())
                    .stored(true)
                    .storagePath(stored.absolutePath())
                    .visionNotes(visionNotes != null && !visionNotes.isBlank() ? visionNotes : null)
                    .message(message)
                    .build();
            return ResponseEntity.ok(ApiResponse.ok(dto, "Upload stored"));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error("Upload failed: " + ex.getMessage()));
        }
    }

    @GetMapping("/demo-screenshot")
    public ResponseEntity<ApiResponse<Map<String, String>>> demoScreenshot() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "fileName", "provider_search_mockup.png",
                "observedElements", "NPI input, Search button, Clear button, results grid"
        )));
    }

    @Data
    @Builder
    public static class UploadDto {
        private UUID id;
        private String fileName;
        private String contentType;
        private long sizeBytes;
        private String category;
        private boolean stored;
        private String storagePath;
        private String visionNotes;
        private String message;
    }
}
