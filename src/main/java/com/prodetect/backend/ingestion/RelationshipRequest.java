package com.prodetect.backend.ingestion;

import jakarta.validation.constraints.NotBlank;

public record RelationshipRequest(
        @NotBlank String sourceValue,
        @NotBlank String targetValue
) {}