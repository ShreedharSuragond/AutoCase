package com.example.autocase.upload;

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

        UploadDto dto = UploadDto.builder()
                .id(UUID.randomUUID())
                .fileName(file.getOriginalFilename())
                .contentType(file.getContentType())
                .sizeBytes(file.getSize())
                .category(normalized)
                .stored(false)
                .message("Upload accepted (" + normalized + "). Metadata retained for AI context; object storage can be wired later.")
                .build();
        return ResponseEntity.ok(ApiResponse.ok(dto, "Upload accepted"));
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
        private String message;
    }
}
