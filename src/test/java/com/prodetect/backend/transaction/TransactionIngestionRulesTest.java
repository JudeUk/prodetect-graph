package com.prodetect.backend.transaction;

import com.prodetect.backend.ingestion.EntityIngestionService;
import com.prodetect.backend.rules.RuleEvaluationService;
import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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

        EntitySchemaRepository entitySchemaRepository =
                mock(EntitySchemaRepository.class);
        EntitySchema customerSchema = new EntitySchema(
                "customer-schema",
                "bank-1",
                "Customer",
                "Customer",
                "[]",
                "[]",
                Instant.now()
        );
        EntitySchema merchantSchema = new EntitySchema(
                "merchant-schema",
                "bank-1",
                "Merchant",
                "Merchant",
                "[]",
                "[]",
                Instant.now()
        );
        when(entitySchemaRepository.findByInstitutionIdAndName(
                "bank-1", "Customer"
        )).thenReturn(Optional.of(customerSchema));
        when(entitySchemaRepository.findByInstitutionIdAndName(
                "bank-1", "Merchant"
        )).thenReturn(Optional.of(merchantSchema));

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
        EntityIngestionService entityIngestionService =
                mock(EntityIngestionService.class);
        when(evaluationService.evaluatePersistedTransaction(
                "bank-1", "transfers", "tx-1"
        )).thenReturn(List.of(Map.of("id", "alert-1")));

        TransactionIngestionService service = new TransactionIngestionService(
                flowRepository,
                entitySchemaRepository,
                client,
                JsonMapper.builder().build(),
                evaluationService,
                entityIngestionService
        );

        Map<String, Object> response = service.ingest(
                "bank-1",
                "transfers",
                Map.of(
                        "transaction", Map.of(
                                "txId", "tx-1",
                                "amount", 125,
                                "currency", "USD",
                                "date", "2026-12-10T00:00:00Z"
                        ),
                        "entities", Map.of(
                                "source", Map.of(
                                        "entityType", "Customer",
                                        "entityId", "customer-1",
                                        "properties", Map.of()
                                ),
                                "destination", Map.of(
                                        "entityType", "Merchant",
                                        "entityId", "merchant-1",
                                        "properties", Map.of()
                                )
                        )
                )
        );

        verify(evaluationService).evaluatePersistedTransaction(
                "bank-1", "transfers", "tx-1"
        );
        verify(entityIngestionService).upsertEntity(
                eq("bank-1"),
                eq("Customer"),
                eq("customer-1"),
                anyMap()
        );
        verify(entityIngestionService).upsertEntity(
                eq("bank-1"),
                eq("Merchant"),
                eq("merchant-1"),
                anyMap()
        );
        verify(entityIngestionService).establishConfiguredRelationships(
                eq("bank-1"),
                eq("Customer"),
                eq("customer-1"),
                anyMap(),
                eq(List.of())
        );
        verify(entityIngestionService).establishConfiguredRelationships(
                eq("bank-1"),
                eq("Merchant"),
                eq("merchant-1"),
                anyMap(),
                eq(List.of())
        );
        assertEquals(List.of(Map.of("id", "alert-1")), response.get("alerts"));
    }
}
