package com.prodetect.backend.rules;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record TransactionRuleRequest(
        @NotBlank String name,
        String flowName,
        @NotBlank String severity,
        @NotBlank String matchMode,
        boolean enabled,
        @NotEmpty List<@Valid RuleCondition> conditions
) {}
