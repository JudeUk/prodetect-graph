package com.prodetect.backend.transaction;


import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;

import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class TransactionFlowConfigurationService {

    private static final Pattern SAFE_NAME =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    private static final Set<String> ALLOWED_TYPES =
            Set.of("STRING", "NUMBER", "BOOLEAN", "DATE");

    private final TransactionFlowConfigurationRepository repository;
    private final EntitySchemaRepository entitySchemaRepository;
    private final ObjectMapper objectMapper;

    public TransactionFlowConfigurationService(
            TransactionFlowConfigurationRepository repository,
            EntitySchemaRepository entitySchemaRepository,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.entitySchemaRepository = entitySchemaRepository;
        this.objectMapper = objectMapper;
    }

    public TransactionFlowConfiguration create(
            TransactionFlowRequest request
    ) {
        validateRequest(request);

        if (repository.findByInstitutionIdAndName(
                request.institutionId(),
                request.name()
        ).isPresent()) {
            throw new IllegalArgumentException(
                    "A transaction flow with this name already exists."
            );
        }

        EntitySchema sourceSchema = entitySchemaRepository
                .findByInstitutionIdAndName(
                        request.institutionId(),
                        request.sourceEntityType()
                )
                .orElseThrow(() -> new IllegalArgumentException(
                        "Source entity schema does not exist: "
                                + request.sourceEntityType()
                ));

        EntitySchema targetSchema = entitySchemaRepository
                .findByInstitutionIdAndName(
                        request.institutionId(),
                        request.targetEntityType()
                )
                .orElseThrow(() -> new IllegalArgumentException(
                        "Destination entity schema does not exist: "
                                + request.targetEntityType()
                ));

        TransactionFlowConfiguration configuration =
                new TransactionFlowConfiguration();

        configuration.setId(UUID.randomUUID().toString());
        configuration.setInstitutionId(request.institutionId());
        configuration.setName(request.name());
        configuration.setLabel(request.label());
        configuration.setSourceEntityType(sourceSchema.getName());
        configuration.setTargetEntityType(targetSchema.getName());

        try {
            configuration.setMappingsJson(
                    objectMapper.writeValueAsString(request.mappings())
            );

            configuration.setFieldsJson(
                    objectMapper.writeValueAsString(request.fields())
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not serialize transaction flow configuration.",
                    exception
            );
        }

        String now = Instant.now().toString();

        configuration.setCreatedAt(now);
        configuration.setUpdatedAt(now);

        return repository.save(configuration);
    }

    public List<TransactionFlowConfiguration> getAll(String institutionId) {
        return repository.findAllByInstitutionId(institutionId);
    }

    public TransactionFlowConfiguration getByName(
            String institutionId,
            String name
    ) {
        return repository.findByInstitutionIdAndName(institutionId, name)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Transaction flow configuration not found."
                ));
    }

    private void validateRequest(TransactionFlowRequest request) {

        validateName(request.name(), "Flow name");

        validateName(request.sourceEntityType(), "Source entity type");
        validateName(request.targetEntityType(), "Target entity type");

        TransactionFlowRequest.FieldMappings mappings = request.mappings();

        validateName(mappings.transactionId(), "Transaction ID mapping");
        validateName(mappings.sourceEntityId(), "Source entity mapping");
        validateName(mappings.targetEntityId(), "Destination entity mapping");
        validateName(mappings.amount(), "Amount mapping");
        validateName(mappings.currency(), "Currency mapping");
        validateName(mappings.transactionDate(), "Transaction date mapping");

        if (mappings.status() != null) {
            validateName(mappings.status(), "Status mapping");
        }

        if (mappings.channel() != null) {
            validateName(mappings.channel(), "Channel mapping");
        }

        if (mappings.reference() != null) {
            validateName(mappings.reference(), "Reference mapping");
        }

        if (request.fields() == null || request.fields().isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one transaction field must be defined."
            );
        }

        Set<String> fieldNames = new java.util.HashSet<>();

        for (TransactionFlowRequest.FieldDefinition field : request.fields()) {

            validateName(field.name(), "Transaction field name");

            if (!fieldNames.add(field.name())) {
                throw new IllegalArgumentException(
                        "Duplicate transaction field: " + field.name()
                );
            }

            if (!ALLOWED_TYPES.contains(field.type().toUpperCase())) {
                throw new IllegalArgumentException(
                        "Unsupported field type: " + field.type()
                );
            }
        }
    }

    private void validateName(String value, String description) {

        if (value == null || !SAFE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Invalid " + description + ": " + value
            );
        }
    }
}
