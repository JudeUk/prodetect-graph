package com.prodetect.backend.schema;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EntitySchemaServiceTest {

    @Test
    void createPersistsRelationshipConfigurationOnTheEntitySchema() {
        EntitySchemaRepository repository = repositoryWithTarget(
                "customerId", "STRING", true);
        when(repository.save(any(EntitySchema.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service(repository).create(
                request("Account", "OWNS", "Customer", "customerId", "STRING"));

        var savedSchema = org.mockito.ArgumentCaptor.forClass(EntitySchema.class);
        verify(repository).save(savedSchema.capture());
        assertTrue(savedSchema.getValue().getRelationshipsJson().contains(
                "\"sourceEntity\":\"Account\""));
        assertTrue(savedSchema.getValue().getRelationshipsJson().contains(
                "\"targetEntity\":\"Customer\""));
    }

    @Test
    void createRejectsRelationshipWhenTargetSchemaDoesNotExist() {
        EntitySchemaRepository repository = mock(EntitySchemaRepository.class);
        when(repository.findByInstitutionIdAndName("bank-1", "Customer"))
                .thenReturn(Optional.empty());

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service(repository).create(
                        request("Account", "OWNS", "Customer", "customerId", "STRING"))
        );

        assertTrue(exception.getMessage().contains(
                "Relationship target entity schema not found"));
        verify(repository, never()).save(any(EntitySchema.class));
    }

    @Test
    void createRejectsRelationshipToUnknownTargetField() {
        EntitySchemaRepository repository = repositoryWithTarget(
                "customerId", "STRING", true);

        assertThrows(
                IllegalArgumentException.class,
                () -> service(repository).create(
                        request("Account", "OWNS", "Customer", "missingField", "STRING"))
        );
        verify(repository, never()).save(any(EntitySchema.class));
    }

    @Test
    void createRejectsRelationshipToNonUniqueTargetField() {
        EntitySchemaRepository repository = repositoryWithTarget(
                "customerId", "STRING", false);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service(repository).create(
                        request("Account", "OWNS", "Customer", "customerId", "STRING"))
        );

        assertTrue(exception.getMessage().contains(
                "Relationship target field must be unique"));
        verify(repository, never()).save(any(EntitySchema.class));
    }

    @Test
    void createRejectsRelationshipWithMismatchedFieldTypes() {
        EntitySchemaRepository repository = repositoryWithTarget(
                "customerId", "NUMBER", true);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service(repository).create(
                        request("Account", "OWNS", "Customer", "customerId", "STRING"))
        );

        assertTrue(exception.getMessage().contains(
                "Relationship field types must match"));
        verify(repository, never()).save(any(EntitySchema.class));
    }

    @Test
    void createRejectsRelationshipWithMismatchedSourceEntity() {
        EntitySchemaRepository repository = repositoryWithTarget(
                "customerId", "STRING", true);

        assertThrows(
                IllegalArgumentException.class,
                () -> service(repository).create(
                        request("WrongSource", "OWNS", "Customer", "customerId", "STRING"))
        );
        verify(repository, never()).save(any(EntitySchema.class));
    }

    private EntitySchemaService service(EntitySchemaRepository repository) {
        ObjectMapper mapper = JsonMapper.builder().build();
        return new EntitySchemaService(
                repository,
                mapper,
                new RelationshipDefinitionValidator(repository, mapper)
        );
    }

    private EntitySchemaRepository repositoryWithTarget(
            String fieldName,
            String type,
            boolean unique
    ) {
        EntitySchemaRepository repository = mock(EntitySchemaRepository.class);
        when(repository.findByInstitutionIdAndName("bank-1", "Customer"))
                .thenReturn(Optional.of(customerSchema(fieldName, type, unique)));
        return repository;
    }

    private EntitySchema customerSchema(
            String fieldName,
            String type,
            boolean unique
    ) {
        String fieldsJson = """
                [{"name":"%s","label":"Customer field","type":"%s","required":true,"unique":%s}]
                """.formatted(fieldName, type, unique);
        return new EntitySchema(
                "customer-schema",
                "bank-1",
                "Customer",
                "Customer",
                fieldsJson,
                "[]",
                Instant.now()
        );
    }

    private SchemaRequest request(
            String sourceEntity,
            String relationshipName,
            String targetEntity,
            String targetField,
            String sourceType
    ) {
        return new SchemaRequest(
                "bank-1",
                "Account",
                "Account",
                List.of(new SchemaRequest.FieldDefinition(
                        "customerId", "Customer ID", sourceType, true, false)),
                List.of(new SchemaRequest.RelationshipDefinition(
                        sourceEntity,
                        relationshipName,
                        targetEntity,
                        "customerId",
                        targetField))
        );
    }
}
