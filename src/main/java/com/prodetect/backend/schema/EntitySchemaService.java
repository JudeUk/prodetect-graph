package com.prodetect.backend.schema;

import com.fasterxml.jackson.core.JsonProcessingException;
// import com.fasterxml.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class EntitySchemaService {

    private final EntitySchemaRepository repository;
    private final ObjectMapper objectMapper;

    public EntitySchemaService(
            EntitySchemaRepository repository,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    public EntitySchema create(SchemaRequest request) {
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