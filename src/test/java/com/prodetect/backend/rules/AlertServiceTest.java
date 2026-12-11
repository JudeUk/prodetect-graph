package com.prodetect.backend.rules;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;
import tools.jackson.databind.json.JsonMapper;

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

class AlertServiceTest {

    private Neo4jClient neo4jClient;
    private final List<String> queries = new ArrayList<>();
    private final List<Map<String, Object>> bindings = new ArrayList<>();
    private AlertService service;

    @BeforeEach
    void setUp() {
        neo4jClient = mock(Neo4jClient.class);
        when(neo4jClient.query(anyString())).thenAnswer(invocation -> {
            String query = invocation.getArgument(0);
            queries.add(query);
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
            when(fetch.one()).thenReturn(Optional.of(Map.of(
                    "alert", Map.of(
                            "id", "alert-1",
                            "status", "NEW",
                            "ruleId", "rule-1",
                            "transactionId", "tx-1",
                            "evidenceJson", "[{\"field\":\"amount\",\"actual\":150}]"
                    )
            )));
            when(fetch.all()).thenReturn(List.of(Map.of(
                    "alert", Map.of(
                            "id", "alert-1",
                            "status", "NEW",
                            "evidenceJson", "[]"
                    )
            )));
            return unbound;
        });
        service = new AlertService(neo4jClient, JsonMapper.builder().build());
    }

    @Test
    void createUsesStableDeduplicationKeyAndReturnsDecodedEvidence() {
        TransactionRule rule = new TransactionRule();
        rule.setId("rule-1");
        rule.setInstitutionId("bank-1");
        rule.setName("Large transfer");
        rule.setSeverity("HIGH");

        Map<String, Object> alert = service.createIfAbsent(
                rule,
                "tx-1",
                "transfers",
                "amount GREATER_THAN 100 matched",
                List.of(Map.of("field", "amount", "actual", 150))
        );

        assertTrue(queries.get(0).contains("MERGE (alert:TransactionAlert"));
        assertTrue(queries.get(0).contains("deduplicationKey: $deduplicationKey"));
        assertEquals("rule-1:tx-1", bindings.get(0).get("deduplicationKey"));
        assertEquals(List.of(Map.of("field", "amount", "actual", 150)),
                alert.get("evidence"));
    }

    @Test
    void repeatedCreateUsesSameDeduplicationIdentity() {
        TransactionRule rule = new TransactionRule();
        rule.setId("rule-1");
        rule.setInstitutionId("bank-1");
        rule.setName("Large transfer");
        rule.setSeverity("HIGH");

        service.createIfAbsent(rule, "tx-1", "transfers", "matched", List.of());
        service.createIfAbsent(rule, "tx-1", "transfers", "matched", List.of());

        assertEquals("rule-1:tx-1", bindings.get(0).get("deduplicationKey"));
        assertEquals(bindings.get(0).get("deduplicationKey"),
                bindings.get(1).get("deduplicationKey"));
        assertTrue(queries.stream().allMatch(query ->
                query.contains("ON CREATE SET")));
    }

    @Test
    void listAppliesInstitutionAndFilterParameters() {
        service.list(
                "bank-1", "new", "high", "rule-1", "tx-1",
                "2026-12-01T00:00:00Z", "2026-12-10T00:00:00Z", 50, 0
        );

        assertTrue(queries.get(0).contains(
                "MATCH (alert:TransactionAlert {institutionId: $institutionId})"));
        assertEquals("NEW", bindings.get(0).get("status"));
        assertEquals("HIGH", bindings.get(0).get("severity"));
        assertEquals("rule-1", bindings.get(0).get("ruleId"));
        assertEquals("tx-1", bindings.get(0).get("transactionId"));
    }

    @Test
    void listRejectsInvalidStatusAndDateRange() {
        assertThrows(IllegalArgumentException.class, () -> service.list(
                "bank-1", "CLOSED", null, null, null, null, null, 50, 0
        ));
        assertThrows(IllegalArgumentException.class, () -> service.list(
                "bank-1", null, null, null, null,
                "2026-12-10T00:00:00Z", "2026-12-01T00:00:00Z", 50, 0
        ));
    }

    @Test
    void statusUpdateRejectsUnknownStatusesAndWritesValidatedStatus() {
        assertThrows(IllegalArgumentException.class,
                () -> service.updateStatus("bank-1", "alert-1", "CLOSED"));

        service.updateStatus("bank-1", "alert-1", "under_review");

        assertEquals("UNDER_REVIEW", bindings.get(0).get("status"));
        assertTrue(queries.get(0).contains("SET alert.status = $status"));
    }
}
