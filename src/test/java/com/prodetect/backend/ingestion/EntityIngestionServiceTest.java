package com.prodetect.backend.ingestion;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.RelationshipDefinitionValidator;
import com.prodetect.backend.schema.SchemaRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EntityIngestionServiceTest {

    private static final String ACCOUNT_FIELDS = """
            [
              {"name":"accountNumber","label":"Account number","type":"STRING","required":true,"unique":true},
              {"name":"customerId","label":"Customer ID","type":"STRING","required":true,"unique":false},
              {"name":"status","label":"Status","type":"STRING","required":false,"unique":false}
            ]
            """;
    private static final String CUSTOMER_FIELDS = """
            [
              {"name":"customerId","label":"Customer ID","type":"STRING","required":true,"unique":true}
            ]
            """;
    private static final String ACCOUNT_RELATIONSHIPS = """
            [
              {"sourceEntity":"Account","name":"OWNS","targetEntity":"Customer","sourceField":"customerId","targetField":"customerId"}
            ]
            """;

    private EntitySchemaRepository schemaRepository;
    private Neo4jClient neo4jClient;
    private EntityIngestionService service;
    private final List<String> queries = new ArrayList<>();
    private final List<Map<String, Object>> bindings = new ArrayList<>();
    private boolean targetExists;

    @BeforeEach
    void setUp() {
        schemaRepository = mock(EntitySchemaRepository.class);
        neo4jClient = mock(Neo4jClient.class);
        ObjectMapper objectMapper = JsonMapper.builder().build();

        when(schemaRepository.findByInstitutionIdAndName("bank-1", "Account"))
                .thenReturn(Optional.of(schema(
                        "Account", ACCOUNT_FIELDS, ACCOUNT_RELATIONSHIPS)));
        when(schemaRepository.findByInstitutionIdAndName("bank-1", "Customer"))
                .thenReturn(Optional.of(schema("Customer", CUSTOMER_FIELDS, "[]")));

        when(neo4jClient.query(anyString())).thenAnswer(invocation -> {
            String cypher = invocation.getArgument(0);
            queries.add(cypher);

            Neo4jClient.UnboundRunnableSpec unbound =
                    mock(Neo4jClient.UnboundRunnableSpec.class);
            Neo4jClient.RunnableSpec runnable =
                    mock(Neo4jClient.RunnableSpec.class);
            @SuppressWarnings("unchecked")
            Neo4jClient.RecordFetchSpec<Map<String, Object>> fetch =
                    mock(Neo4jClient.RecordFetchSpec.class);

            when(unbound.bindAll(anyMap())).thenAnswer(bindInvocation -> {
                bindings.add(new HashMap<>(bindInvocation.getArgument(0)));
                return runnable;
            });
            when(runnable.fetch()).thenReturn(fetch);
            when(fetch.one()).thenReturn(
                    cypher.contains("MERGE (n:Entity")
                            ? Optional.of(Map.of("entityId", "account-1"))
                            : Optional.of(Map.of("relationshipType", "OWNS"))
            );
            when(fetch.all()).thenReturn(targetExists
                    ? List.of(Map.of("targetId", "customer-1"))
                    : List.of());
            return unbound;
        });

        service = new EntityIngestionService(
                schemaRepository,
                new RelationshipDefinitionValidator(schemaRepository, objectMapper),
                neo4jClient,
                objectMapper
        );
    }

    @Test
    void ingestionCreatesConfiguredSourceToTargetRelationship() {
        targetExists = true;

        service.ingest("bank-1", "Account", accountPayload("customer-1"));

        assertEquals(3, queries.size());
        String relationshipQuery = queries.get(2);
        assertTrue(relationshipQuery.contains("MERGE (source)-[r:RELATED_TO"));
        assertTrue(relationshipQuery.contains("}]->(target)"));
        assertTrue(relationshipQuery.contains("relationshipKind: 'CONFIGURED'"));
        assertTrue(relationshipQuery.contains(
                "relationshipDefinitionId: $definitionId"));
        assertEquals("Account", bindings.get(2).get("sourceEntity"));
        assertEquals("Customer", bindings.get(2).get("targetEntity"));
        assertEquals("customer-1", bindings.get(0).get("targetValue"));
        assertEquals("Account.OWNS", bindings.get(2).get("definitionId"));
    }

    @Test
    void ingestionRejectsMissingTargetBeforeWritingSourceEntity() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.ingest(
                        "bank-1",
                        "Account",
                        accountPayload("missing-customer")
                )
        );

        assertTrue(exception.getMessage().contains(
                "Relationship target not found or is not unique"));
        assertEquals(1, queries.size());
        assertTrue(queries.get(0).contains("RETURN target.entityId AS targetId"));
        assertEquals("missing-customer", bindings.get(0).get("targetValue"));
    }

    @Test
    void reingestionReplacesOnlyTheMatchingConfiguredRelationship() {
        targetExists = true;

        service.ingest("bank-1", "Account", accountPayload("customer-1"));
        service.ingest("bank-1", "Account", accountPayload("customer-2"));

        String relationshipUpdateQuery = queries.get(5);
        assertTrue(relationshipUpdateQuery.contains(
                "relationshipKind: 'CONFIGURED'"));
        assertTrue(relationshipUpdateQuery.contains(
                "relationshipDefinitionId: $definitionId"));
        assertTrue(relationshipUpdateQuery.contains("DELETE oldRelationship"));
        assertEquals("Account.OWNS", bindings.get(5).get("definitionId"));
        assertEquals("customer-2", bindings.get(3).get("targetValue"));
    }

    @Test
    void unifiedUpsertDoesNotOverwriteMissingOptionalProperties() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("accountNumber", "account-1");
        properties.put("customerId", "customer-1");
        properties.put("status", null);

        service.upsertEntity(
                "bank-1",
                "Account",
                "account-1",
                properties
        );

        @SuppressWarnings("unchecked")
        Map<String, Object> persisted =
                (Map<String, Object>) bindings.get(0).get("properties");
        assertEquals("account-1", persisted.get("accountNumber"));
        assertEquals("customer-1", persisted.get("customerId"));
        assertTrue(!persisted.containsKey("status"));
    }

    private Map<String, Object> accountPayload(String customerId) {
        return Map.of(
                "accountNumber", "account-1",
                "customerId", customerId
        );
    }

    private EntitySchema schema(String name, String fields, String relationships) {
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
