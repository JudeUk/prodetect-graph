package com.prodetect.backend.rules;

import jakarta.validation.constraints.NotBlank;

public record RuleCondition(
        @NotBlank String dataSource,
        @NotBlank String field,
        @NotBlank String operator,
        Object value,
        String entityType,
        String entityRole,
        String relationshipType
) {}
