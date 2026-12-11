package com.prodetect.backend.schema;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record SchemaRequest(
        @NotBlank String institutionId,
        @NotBlank String name,
        @NotBlank String label,
        @NotEmpty List<@Valid FieldDefinition> fields,
        List<@Valid RelationshipDefinition> relationships
) {
    public record FieldDefinition(
            @NotBlank String name,
            @NotBlank String label,
            @NotBlank String type,
            boolean required,
            boolean unique
    ) {}

    /**
     * Defines an edge from sourceEntity to targetEntity, matched by the
     * configured source and target fields.
     */
    public record RelationshipDefinition(
            @NotBlank String sourceEntity,
            @NotBlank String name,
            @NotBlank String targetEntity,
            @NotBlank String sourceField,
            @NotBlank String targetField
    ) {}
}