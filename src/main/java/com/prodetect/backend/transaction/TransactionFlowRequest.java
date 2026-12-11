
package com.prodetect.backend.transaction;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record TransactionFlowRequest(

        @NotBlank
        String institutionId,

        @NotBlank
        String name,

        @NotBlank
        String label,

        @NotBlank
        String sourceEntityType,

        @NotBlank
        String targetEntityType,

        @NotNull
        @Valid
        FieldMappings mappings,

        @NotEmpty
        List<@Valid FieldDefinition> fields

) {

    public record FieldMappings(

            @NotBlank String transactionId,
            @NotBlank String sourceEntityId,
            @NotBlank String targetEntityId,
            @NotBlank String amount,
            @NotBlank String currency,
            @NotBlank String transactionDate,

            String status,
            String channel,
            String reference

    ) {}

    public record FieldDefinition(

            @NotBlank String name,
            @NotBlank String label,
            @NotBlank String type,
            boolean required

    ) {}
}

