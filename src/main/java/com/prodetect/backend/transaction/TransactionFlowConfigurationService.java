package com.prodetect.backend.transaction;


import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.SchemaRequest;

import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.type.TypeReference;

import java.time.Instant;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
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

        List<TransactionFlowRequest.ParticipantDefinition> participants =
                normalizeParticipants(request, sourceSchema, targetSchema);

        try {
            configuration.setMappingsJson(
                    objectMapper.writeValueAsString(request.mappings())
            );

            configuration.setFieldsJson(
                    objectMapper.writeValueAsString(request.fields())
            );

            configuration.setParticipantsJson(
                    objectMapper.writeValueAsString(participants)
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

        if (request.participants() != null) {
            Set<String> roles = new HashSet<>();
            for (TransactionFlowRequest.ParticipantDefinition participant :
                    request.participants()) {
                validateName(participant.role(), "Participant role");
                validateName(participant.entityType(), "Participant entity type");
                validateName(
                        participant.identifierMapping(),
                        "Participant identifier mapping"
                );
                if (!roles.add(participant.role())) {
                    throw new IllegalArgumentException(
                            "Duplicate participant role: " + participant.role()
                    );
                }
                if (participant.properties() == null
                        || participant.relationships() == null) {
                    throw new IllegalArgumentException(
                            "Participant properties and relationships must be lists."
                    );
                }
            }
        }
    }

        private List<TransactionFlowRequest.ParticipantDefinition>
        normalizeParticipants(
                TransactionFlowRequest request,
                EntitySchema sourceSchema,
                EntitySchema targetSchema
        ) {
            if (request.participants() == null || request.participants().isEmpty()) {
                return List.of(
                        participant(
                                "source",
                                sourceSchema.getName(),
                                request.mappings().sourceEntityId(),
                                List.of()
                        ),
                        participant(
                                "destination",
                                targetSchema.getName(),
                                request.mappings().targetEntityId(),
                                List.of()
                        )
                );
            }

            Map<String, TransactionFlowRequest.ParticipantDefinition> byRole =
                    new HashMap<>();
            for (TransactionFlowRequest.ParticipantDefinition participant :
                    request.participants()) {
                byRole.put(participant.role(), participant);
            }

            TransactionFlowRequest.ParticipantDefinition source =
                    byRole.get("source");
            TransactionFlowRequest.ParticipantDefinition destination =
                    byRole.get("destination");
            if (source == null || destination == null) {
                throw new IllegalArgumentException(
                        "Participants must define source and destination roles."
                );
            }
            if (!source.required() || !destination.required()) {
                throw new IllegalArgumentException(
                        "Source and destination participants are required."
                );
            }
            if (!source.entityType().equals(sourceSchema.getName())
                    || !destination.entityType().equals(targetSchema.getName())) {
                throw new IllegalArgumentException(
                        "Source and destination participant entity types "
                                + "must match the transaction flow."
                );
            }

            List<TransactionFlowRequest.ParticipantDefinition> normalized =
                    new ArrayList<>();
            for (TransactionFlowRequest.ParticipantDefinition participant :
                    request.participants()) {
                validateParticipant(
                        request.institutionId(),
                        participant
                );
                normalized.add(participant);
            }
            return normalized;
        }

        private TransactionFlowRequest.ParticipantDefinition participant(
                String role,
                String entityType,
                String identifierMapping,
                List<TransactionFlowRequest.ParticipantPropertyDefinition> properties
        ) {
            return new TransactionFlowRequest.ParticipantDefinition(
                    role,
                    entityType,
                    true,
                    identifierMapping,
                    properties,
                    List.of()
            );
        }

        private void validateParticipant(
                String institutionId,
                TransactionFlowRequest.ParticipantDefinition participant
        ) {
            EntitySchema schema = entitySchemaRepository
                    .findByInstitutionIdAndName(
                            institutionId,
                            participant.entityType()
                    )
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Participant entity schema does not exist: "
                                    + participant.entityType()
                    ));

            List<SchemaRequest.FieldDefinition> fields = readFields(schema);
            Set<String> fieldNames = new HashSet<>();
            for (SchemaRequest.FieldDefinition field : fields) {
                fieldNames.add(field.name());
            }

            Set<String> selectedProperties = new HashSet<>();
            for (TransactionFlowRequest.ParticipantPropertyDefinition property :
                    participant.properties()) {
                validateName(property.name(), "Participant property");
                if (!fieldNames.contains(property.name())) {
                    throw new IllegalArgumentException(
                            "Participant property is not defined in entity schema: "
                                    + participant.entityType() + "." + property.name()
                    );
                }
                if (!selectedProperties.add(property.name())) {
                    throw new IllegalArgumentException(
                            "Duplicate participant property: " + property.name()
                    );
                }
            }

            Set<String> relationshipNames = new HashSet<>();
            for (SchemaRequest.RelationshipDefinition relationship :
                    readRelationships(schema)) {
                relationshipNames.add(relationship.name());
            }
            for (String relationshipName : participant.relationships()) {
                if (!relationshipNames.contains(relationshipName)) {
                    throw new IllegalArgumentException(
                            "Configured relationship not found for participant: "
                                    + participant.entityType() + "." + relationshipName
                    );
                }
            }
        }

        private List<SchemaRequest.FieldDefinition> readFields(EntitySchema schema) {
            try {
                return objectMapper.readValue(
                        schema.getFieldsJson(),
                        new TypeReference<List<SchemaRequest.FieldDefinition>>() {}
                );
            } catch (Exception exception) {
                throw new IllegalStateException(
                        "Could not read participant entity schema.",
                        exception
                );
            }
        }

        private List<SchemaRequest.RelationshipDefinition> readRelationships(
                EntitySchema schema
        ) {
            if (schema.getRelationshipsJson() == null
                    || schema.getRelationshipsJson().isBlank()) {
                return List.of();
            }
            try {
                return objectMapper.readValue(
                        schema.getRelationshipsJson(),
                        new TypeReference<List<SchemaRequest.RelationshipDefinition>>() {}
                );
            } catch (Exception exception) {
                throw new IllegalStateException(
                        "Could not read participant relationships.",
                        exception
                );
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
