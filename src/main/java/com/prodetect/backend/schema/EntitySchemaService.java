package com.prodetect.backend.schema;

import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class EntitySchemaService {

    private final EntitySchemaRepository repository;
    private final ObjectMapper objectMapper;
    private final RelationshipDefinitionValidator relationshipValidator;

    public EntitySchemaService(
            EntitySchemaRepository repository,
            ObjectMapper objectMapper,
            RelationshipDefinitionValidator relationshipValidator
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.relationshipValidator = relationshipValidator;
    }

    public EntitySchema create(SchemaRequest request) {
        validateRelationships(request);

        EntitySchema schema = new EntitySchema(
                UUID.randomUUID().toString(),
                request.institutionId(),
                request.name(),
                request.label(),
                objectMapper.writeValueAsString(request.fields()),
                objectMapper.writeValueAsString(
                        request.relationships() == null
                                ? List.of()
                                : request.relationships()
                ),
                Instant.now()
        );

        return repository.save(schema);
    }

    private void validateRelationships(SchemaRequest request) {
        if (request.relationships() == null) {
            return;
        }

        Set<String> relationshipNames = new HashSet<>();

        for (SchemaRequest.RelationshipDefinition relationship :
                request.relationships()) {
            if (!relationshipNames.add(relationship.name())) {
                throw new IllegalArgumentException(
                        "Duplicate relationship name: " + relationship.name()
                );
            }
            relationshipValidator.validate(
                    request.institutionId(),
                    request.name(),
                    request.fields(),
                    relationship
            );
        }
    }

    public List<EntitySchema> findByInstitution(String institutionId) {
        return repository.findAllByInstitutionId(institutionId);
    }

    public EntitySchema findById(String id) {
        return repository.findById(id)
                .orElseThrow(() ->
                        new SchemaNotFoundException("Schema not found: " + id));
    }

    public void delete(String id) {
        if (!repository.existsById(id)) {
            throw new SchemaNotFoundException("Schema not found: " + id);
        }

        repository.deleteById(id);
    }

    public static class SchemaNotFoundException extends RuntimeException {
        public SchemaNotFoundException(String message) {
            super(message);
        }
    }
}