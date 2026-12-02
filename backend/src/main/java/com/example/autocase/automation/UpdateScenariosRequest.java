package com.example.autocase.automation;

import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class UpdateScenariosRequest {
    private List<ScenarioUpdate> scenarios;

    @Data
    public static class ScenarioUpdate {
        private UUID id;
        private String title;
        private String scenarioType;
        private String description;
        private String status;
        private Boolean selected;
    }
}
