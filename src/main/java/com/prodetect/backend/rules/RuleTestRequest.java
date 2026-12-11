package com.prodetect.backend.rules;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.Map;

public record RuleTestRequest(
        @NotBlank String flowName,
        @NotEmpty Map<String, Object> transaction
) {}
