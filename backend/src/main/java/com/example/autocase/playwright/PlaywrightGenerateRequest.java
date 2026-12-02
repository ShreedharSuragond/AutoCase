package com.example.autocase.playwright;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class PlaywrightGenerateRequest {
    @NotBlank
    private String flowName;

    /** Page under test */
    private String targetUrl = "";

    /** Optional project to attach a saved generation */
    private UUID projectId;

    /** Persist generation into History when true and projectId set */
    private boolean saveToHistory = false;

    @NotEmpty
    private List<RecordedElementDto> elements = new ArrayList<>();

    /** Optional raw Playwright codegen paste (merged with elements) */
    private String codegenPaste;
}
