package com.prodetect.backend.rules;

import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.transaction.TransactionFlowConfiguration;
import com.prodetect.backend.transaction.TransactionFlowConfigurationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RuleEvaluationServiceTest {

    private TransactionRule rule;
    private TransactionRuleRepository ruleRepository;
    private TransactionFlowConfigurationRepository flowRepository;
    private Neo4jClient neo4jClient;
    private AlertService alertService;
    private RuleEvaluationService service;
    private TransactionFlowConfiguration flow;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = JsonMapper.builder().build();
        ruleRepository = mock(TransactionRuleRepository.class);
        flowRepository = mock(TransactionFlowConfigurationRepository.class);
        neo4jClient = mock(Neo4jClient.class);
        alertService = mock(AlertService.class);
        TransactionRuleService ruleService = new TransactionRuleService(
                ruleRepository,
                flowRepository,
                mock(EntitySchemaRepository.class),
                mapper
        );

        rule = new TransactionRule();
        rule.setId("rule-1");
        rule.setInstitutionId("bank-1");
        rule.setName("Large risky transfer");
        rule.setFlowName("transfers");
        rule.setSeverity("HIGH");
        rule.setMatchMode("AND");
        rule.setEnabled(true);
        rule.setConditionsJson("""
                [
                  {"dataSource":"TRANSACTION","field":"amount","operator":"GREATER_THAN","value":100},
                  {"dataSource":"ENTITY","field":"riskScore","operator":"GREATER_THAN_OR_EQUAL","value":8,"entityType":"Customer","entityRole":"SOURCE"}
                ]
                """);
        when(ruleRepository.findByInstitutionIdAndId("bank-1", "rule-1"))
                .thenReturn(Optional.of(rule));

        flow = new TransactionFlowConfiguration();
        flow.setInstitutionId("bank-1");
        flow.setName("transfers");
        flow.setSourceEntityType("Customer");
        flow.setTargetEntityType("Merchant");
        flow.setMappingsJson("""
                {"transactionId":"txId","sourceEntityId":"from","targetEntityId":"to","amount":"amount","currency":"currency","transactionDate":"date","status":null,"channel":null,"reference":null}
                """);
        flow.setFieldsJson("[]");
        when(flowRepository.findByInstitutionIdAndName("bank-1", "transfers"))
                .thenReturn(Optional.of(flow));

        when(neo4jClient.query(anyString())).thenAnswer(invocation -> {
            String cypher = invocation.getArgument(0);
            Neo4jClient.UnboundRunnableSpec unbound =
                    mock(Neo4jClient.UnboundRunnableSpec.class);
            Neo4jClient.RunnableSpec runnable =
                    mock(Neo4jClient.RunnableSpec.class);
            AtomicReference<Map<String, Object>> boundParameters =
                    new AtomicReference<>(Map.of());
            @SuppressWarnings("unchecked")
            Neo4jClient.RecordFetchSpec<Map<String, Object>> fetch =
                    mock(Neo4jClient.RecordFetchSpec.class);
            when(unbound.bindAll(anyMap())).thenAnswer(bindInvocation -> {
                Map<?, ?> bound = bindInvocation.getArgument(0);
                Map<String, Object> values = new HashMap<>();
                bound.forEach((key, value) ->
                        values.put(String.valueOf(key), value));
                boundParameters.set(values);
                return runnable;
            });
            when(runnable.fetch()).thenReturn(fetch);
            when(fetch.one()).thenAnswer(one -> {
                if (cypher.contains("MATCH (tx:Transaction")) {
                    return Optional.of(Map.of(
                            "transaction", Map.of(
                                    "transactionId", "stored-1",
                                    "amount", 150,
                                    "flowName", "transfers"
                            ),
                            "source", Map.of(
                                    "institutionId", "bank-1",
                                    "entityType", "Customer",
                                    "entityId", "customer-1",
                                    "riskScore", 9
                            ),
                            "target", Map.of(
                                    "institutionId", "bank-1",
                                    "entityType", "Merchant",
                                    "entityId", "merchant-1"
                            )
                    ));
                }
                String type = String.valueOf(boundParameters.get().get("entityType"));
                Map<String, Object> entity = type.equals("Customer")
                        ? Map.of("institutionId", "bank-1", "entityType", "Customer",
                                "entityId", "customer-1", "riskScore", 9)
                        : Map.of("institutionId", "bank-1", "entityType", "Merchant",
                                "entityId", "merchant-1");
                return Optional.of(Map.of("entity", entity));
            });
            when(fetch.all()).thenReturn(cypher.contains("MATCH (anchor:Entity)")
                    ? List.of(Map.of("entity", Map.of(
                            "institutionId", "bank-1",
                            "entityType", "Merchant",
                            "entityId", "related-merchant",
                            "riskCode", "HIGH"
                    )))
                    : List.of());
            return unbound;
        });

        service = new RuleEvaluationService(
                ruleRepository,
                ruleService,
                flowRepository,
                alertService,
                neo4jClient,
                mapper
        );
    }

    @Test
    void testRuleEvaluatesTransactionAndSourceEntityWithoutCreatingAlerts() {
        Map<String, Object> result = service.testRule(
                "bank-1",
                "rule-1",
                new RuleTestRequest("transfers", Map.of(
                        "txId", "sample-1",
                        "from", "customer-1",
                        "to", "merchant-1",
                        "amount", 150,
                        "currency", "USD",
                        "date", "2026-12-10T00:00:00Z"
                ))
        );

        assertEquals(true, result.get("matched"));
        assertEquals(2, ((List<?>) result.get("evidence")).size());
    }

    @Test
    void testRuleReturnsNonMatchWhenNumericConditionFails() {
        Map<String, Object> result = service.testRule(
                "bank-1",
                "rule-1",
                new RuleTestRequest("transfers", Map.of(
                        "txId", "sample-2",
                        "from", "customer-1",
                        "to", "merchant-1",
                        "amount", 50,
                        "currency", "USD",
                        "date", "2026-12-10T00:00:00Z"
                ))
        );

        assertFalse((Boolean) result.get("matched"));
        assertTrue(((List<?>) result.get("evidence")).isEmpty());
    }

    @Test
    void testRuleResolvesConfiguredRelatedEntities() {
        rule.setConditionsJson("""
                [{"dataSource":"ENTITY","field":"riskCode","operator":"EQUALS","value":"HIGH","entityType":"Merchant","entityRole":"RELATED","relationshipType":"MANAGES"}]
                """);

        Map<String, Object> result = service.testRule(
                "bank-1",
                "rule-1",
                new RuleTestRequest("transfers", Map.of(
                        "txId", "sample-3",
                        "from", "customer-1",
                        "to", "merchant-1",
                        "amount", 25,
                        "currency", "USD",
                        "date", "2026-12-10T00:00:00Z"
                ))
        );

        assertEquals(true, result.get("matched"));
        Map<?, ?> evidence = (Map<?, ?>) ((List<?>) result.get("evidence")).getFirst();
        assertEquals("related-merchant", evidence.get("entityId"));
    }

    @Test
    void testRuleEvaluatesConfiguredAdditionalParticipantRole() {
        flow.setParticipantsJson("""
                [
                  {"role":"source","entityType":"Customer","required":true,"identifierMapping":"customerId","properties":[],"relationships":[]},
                  {"role":"destination","entityType":"Merchant","required":true,"identifierMapping":"merchantId","properties":[],"relationships":[]},
                  {"role":"device","entityType":"Device","required":true,"identifierMapping":"deviceId","properties":[],"relationships":[]}
                ]
                """);
        rule.setConditionsJson("""
                [{"dataSource":"ENTITY","field":"riskScore","operator":"GREATER_THAN","value":8,"entityType":"Device","entityRole":"DEVICE"}]
                """);

        Map<String, Object> result = service.testRule(
                "bank-1",
                "rule-1",
                new RuleTestRequest(
                        "transfers",
                        Map.of(
                                "txId", "sample-device",
                                "from", "customer-1",
                                "to", "merchant-1",
                                "amount", 25,
                                "currency", "USD",
                                "date", "2026-12-10T00:00:00Z"
                        ),
                        Map.of(
                                "device", Map.of(
                                        "entityType", "Device",
                                        "entityId", "device-1",
                                        "properties", Map.of("riskScore", 9)
                                )
                        )
                )
        );

        assertEquals(true, result.get("matched"));
        Map<?, ?> evidence = (Map<?, ?>) ((List<?>) result.get("evidence")).getFirst();
        assertEquals("device-1", evidence.get("entityId"));
    }

    @Test
    void testRuleSupportsContainsInAndExistenceOperators() {
        rule.setConditionsJson("""
                [{"dataSource":"TRANSACTION","field":"currency","operator":"IN","value":["USD","EUR"]}]
                """);
        assertEquals(true, testTransaction("USD").get("matched"));

        rule.setConditionsJson("""
                [{"dataSource":"TRANSACTION","field":"currency","operator":"CONTAINS","value":"US"}]
                """);
        assertEquals(true, testTransaction("USD").get("matched"));

        rule.setConditionsJson("""
                [{"dataSource":"TRANSACTION","field":"status","operator":"EXISTS"}]
                """);
        assertEquals(false, testTransaction("USD").get("matched"));

        rule.setConditionsJson("""
                [{"dataSource":"TRANSACTION","field":"status","operator":"NOT_EXISTS"}]
                """);
        assertEquals(true, testTransaction("USD").get("matched"));
    }

    @Test
    void persistedTransactionCreatesOneAlertForEachMatchingEnabledRule() {
        TransactionRule secondRule = new TransactionRule();
        secondRule.setId("rule-2");
        secondRule.setInstitutionId("bank-1");
        secondRule.setName("High risk customer");
        secondRule.setFlowName(null);
        secondRule.setSeverity("CRITICAL");
        secondRule.setMatchMode("AND");
        secondRule.setEnabled(true);
        secondRule.setConditionsJson("""
                [{"dataSource":"ENTITY","field":"riskScore","operator":"GREATER_THAN","value":8,"entityType":"Customer","entityRole":"SOURCE"}]
                """);
        when(ruleRepository.findAllByInstitutionIdAndEnabledTrue("bank-1"))
                .thenReturn(List.of(rule, secondRule));
        when(alertService.createIfAbsent(
                org.mockito.ArgumentMatchers.any(),
                anyString(),
                anyString(),
                anyString(),
                anyList()
        )).thenReturn(Map.of("status", "NEW"));

        List<Map<String, Object>> alerts =
                service.evaluatePersistedTransaction(
                        "bank-1", "transfers", "stored-1");

        assertEquals(2, alerts.size());
        verify(alertService, times(2)).createIfAbsent(
                org.mockito.ArgumentMatchers.any(),
                anyString(),
                anyString(),
                anyString(),
                anyList()
        );
    }

    private Map<String, Object> testTransaction(String currency) {
        return service.testRule(
                "bank-1",
                "rule-1",
                new RuleTestRequest("transfers", Map.of(
                        "txId", "sample-operator",
                        "from", "customer-1",
                        "to", "merchant-1",
                        "amount", 25,
                        "currency", currency,
                        "date", "2026-12-10T00:00:00Z"
                ))
        );
    }
}
