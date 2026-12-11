package com.prodetect.backend.ingestion;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.RelationshipDefinitionValidator;
import com.prodetect.backend.schema.SchemaRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.neo4j.driver.summary.ResultSummary;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EntityRelationshipServiceTest {

    private EntitySchemaRepository schemaRepository;
    private Neo4jClient neo4jClient;
    private Neo4jClient.UnboundRunnableSpec unbound;
    private EntitySchema sourceSchema;
    private EntityRelationshipService service;

    @BeforeEach
    void setUp() {
        schemaRepository = mock(EntitySchemaRepository.class);
        neo4jClient = mock(Neo4jClient.class);
        ObjectMapper objectMapper = JsonMapper.builder().build();

        sourceSchema = schema(
                "Account",
                """
                [
                  {"name":"accountNumber","label":"Account number","type":"STRING","required":true,"unique":true},
                  {"name":"customerId","label":"Customer ID","type":"STRING","required":true,"unique":false},
                  {"name":"otherCustomerId","label":"Other customer ID","type":"STRING","required":false,"unique":false}
                ]
                """,
                "[]"
        );
        when(schemaRepository.findByInstitutionIdAndName("bank-1", "Account"))
                .thenReturn(Optional.of(sourceSchema));
        when(schemaRepository.findByInstitutionIdAndName("bank-1", "Customer"))
                .thenReturn(Optional.of(schema(
                        "Customer",
                        """
                        [{"name":"customerId","label":"Customer ID","type":"STRING","required":true,"unique":true}]
                        """,
                        "[]"
                )));
        when(schemaRepository.save(any(EntitySchema.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        unbound = mock(Neo4jClient.UnboundRunnableSpec.class);
        Neo4jClient.RunnableSpec runnable =
                mock(Neo4jClient.RunnableSpec.class);
        when(neo4jClient.query(anyString())).thenReturn(unbound);
        when(unbound.bindAll(anyMap())).thenReturn(runnable);
        when(runnable.run()).thenReturn(mock(ResultSummary.class));

        service = new EntityRelationshipService(
                schemaRepository,
                new RelationshipDefinitionValidator(schemaRepository, objectMapper),
                neo4jClient,
                objectMapper
        );
    }

    @Test
    void createAndListPersistReusableRelationshipDefinitions() {
        SchemaRequest.RelationshipDefinition definition =
                definition("OWNS", "customerId");

        service.createDefinition("bank-1", "Account", definition);

        assertEquals(List.of(definition),
                service.listDefinitions("bank-1", "Account"));
        verify(schemaRepository).save(sourceSchema);
        assertTrue(sourceSchema.getRelationshipsJson().contains(
                "\"sourceEntity\":\"Account\""));
    }

    @Test
    void updateDefinitionChangesStoredMatchingRuleWithoutTouchingOtherDefinitions() {
        SchemaRequest.RelationshipDefinition existing =
                definition("OWNS", "customerId");
        SchemaRequest.RelationshipDefinition unrelated =
                definition("BILLS_TO", "otherCustomerId");
        sourceSchema.setRelationshipsJson(
                JsonMapper.builder().build().writeValueAsString(
                        List.of(existing, unrelated)
                )
        );

        SchemaRequest.RelationshipDefinition updated =
                definition("OWNS", "otherCustomerId");
        service.updateDefinition("bank-1", "Account", "OWNS", updated);

        assertEquals(List.of(updated, unrelated),
                service.listDefinitions("bank-1", "Account"));
    }

    @Test
    void createRejectsDuplicateDefinitionName() {
        sourceSchema.setRelationshipsJson(
                JsonMapper.builder().build().writeValueAsString(
                        List.of(definition("OWNS", "customerId"))
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.createDefinition(
                        "bank-1", "Account", definition("OWNS", "otherCustomerId"))
        );
    }

    @Test
    void deletingDefinitionRemovesOnlyItsConfiguredGraphEdges() {
        sourceSchema.setRelationshipsJson(
                JsonMapper.builder().build().writeValueAsString(
                        List.of(definition("OWNS", "customerId"))
                )
        );

        service.deleteDefinition("bank-1", "Account", "OWNS");

        assertEquals("[]", sourceSchema.getRelationshipsJson());
        verify(unbound).bindAll(argThat(parameters ->
                "Account.OWNS".equals(parameters.get("definitionId"))));
        verify(neo4jClient).query(argThat((String query) ->
                query.contains("relationshipKind: 'CONFIGURED'")
                        && query.contains("relationshipDefinitionId: $definitionId")
                        && query.contains("DELETE relationship")));
    }

    private SchemaRequest.RelationshipDefinition definition(
            String name,
            String sourceField
    ) {
        return new SchemaRequest.RelationshipDefinition(
                "Account",
                name,
                "Customer",
                sourceField,
                "customerId"
        );
    }

    private EntitySchema schema(
            String name,
            String fields,
            String relationships
    ) {
        return new EntitySchema(
                name,
                "bank-1",
                name,
                name,
                fields,
                relationships,
                Instant.now()
        );
    }
}
