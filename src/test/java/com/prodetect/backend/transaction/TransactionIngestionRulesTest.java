package com.prodetect.backend.transaction;

import com.prodetect.backend.rules.RuleEvaluationService;
import com.prodetect.backend.schema.EntitySchemaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionIngestionRulesTest {

    @Test
    void ingestionEvaluatesRulesAfterTransactionIsSaved() {
        TransactionFlowConfigurationRepository flowRepository =
                mock(TransactionFlowConfigurationRepository.class);
        TransactionFlowConfiguration flow = new TransactionFlowConfiguration();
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

        Neo4jClient client = mock(Neo4jClient.class);
        Neo4jClient.UnboundRunnableSpec unbound =
                mock(Neo4jClient.UnboundRunnableSpec.class);
        Neo4jClient.RunnableSpec runnable = mock(Neo4jClient.RunnableSpec.class);
        @SuppressWarnings("unchecked")
        Neo4jClient.RecordFetchSpec<Map<String, Object>> fetch =
                mock(Neo4jClient.RecordFetchSpec.class);
        when(client.query(anyString())).thenReturn(unbound);
        when(unbound.bindAll(anyMap())).thenReturn(runnable);
        when(runnable.fetch()).thenReturn(fetch);
        when(fetch.one()).thenReturn(Optional.of(Map.of(
                "transaction", Map.of("transactionId", "tx-1"),
                "sourceEntityId", "customer-1",
                "targetEntityId", "merchant-1"
        )));

        RuleEvaluationService evaluationService =
                mock(RuleEvaluationService.class);
        when(evaluationService.evaluatePersistedTransaction(
                "bank-1", "transfers", "tx-1"
        )).thenReturn(List.of(Map.of("id", "alert-1")));

        TransactionIngestionService service = new TransactionIngestionService(
                flowRepository,
                mock(EntitySchemaRepository.class),
                client,
                JsonMapper.builder().build(),
                evaluationService
        );

        Map<String, Object> response = service.ingest(
                "bank-1",
                "transfers",
                Map.of(
                        "txId", "tx-1",
                        "from", "customer-1",
                        "to", "merchant-1",
                        "amount", 125,
                        "currency", "USD",
                        "date", "2026-12-10T00:00:00Z"
                )
        );

        verify(evaluationService).evaluatePersistedTransaction(
                "bank-1", "transfers", "tx-1"
        );
        assertEquals(List.of(Map.of("id", "alert-1")), response.get("alerts"));
    }
}
