package com.prodetect.backend.rules;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.Map;

public record RuleTestRequest(
        @NotBlank String flowName,
        @NotEmpty Map<String, Object> transaction,
        Map<String, Object> entities
) {
    public RuleTestRequest(
            String flowName,
            Map<String, Object> transaction
    ) {
        this(flowName, transaction, Map.of());
    }
}
