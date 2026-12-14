package com.prodetect.backend.transaction;

import com.prodetect.backend.ingestion.EntityIngestionService;
import com.prodetect.backend.rules.RuleEvaluationService;
import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UnifiedTransactionIngestionValidationTest {

    @Test
    void validatesAllRequiredParticipantsBeforeEntityPersistence() {
        TransactionFlowConfigurationRepository flowRepository =
                mock(TransactionFlowConfigurationRepository.class);
        TransactionFlowConfiguration flow = new TransactionFlowConfiguration();
        flow.setInstitutionId("bank-1");
        flow.setName("transfers");
        flow.setSourceEntityType("Account");
        flow.setTargetEntityType("Wallet");
        flow.setMappingsJson("""
                {"transactionId":"txId","sourceEntityId":"sourceEntityId","targetEntityId":"targetEntityId","amount":"amount","currency":"currency","transactionDate":"date","status":null,"channel":null,"reference":null}
                """);
        flow.setFieldsJson("[]");
        flow.setParticipantsJson("""
                [
                  {"role":"source","entityType":"Account","required":true,"identifierMapping":"accountId","properties":[],"relationships":[]},
                  {"role":"destination","entityType":"Wallet","required":true,"identifierMapping":"walletId","properties":[],"relationships":[]},
                  {"role":"customer","entityType":"Customer","required":true,"identifierMapping":"customerId","properties":[],"relationships":[]}
                ]
                """);
        when(flowRepository.findByInstitutionIdAndName("bank-1", "transfers"))
                .thenReturn(Optional.of(flow));

        EntitySchemaRepository schemaRepository =
                mock(EntitySchemaRepository.class);
        schemaRepository(schemaRepository, "Account");
        schemaRepository(schemaRepository, "Wallet");
        schemaRepository(schemaRepository, "Customer");

        EntityIngestionService entityIngestionService =
                mock(EntityIngestionService.class);
        TransactionIngestionService service =
                new TransactionIngestionService(
                        flowRepository,
                        schemaRepository,
                        mock(Neo4jClient.class),
                        JsonMapper.builder().build(),
                        mock(RuleEvaluationService.class),
                        entityIngestionService
                );

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> service.ingest(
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
                                                "entityType", "Account",
                                                "entityId", "account-1",
                                                "properties", Map.of()
                                        ),
                                        "destination", Map.of(
                                                "entityType", "Wallet",
                                                "entityId", "wallet-1",
                                                "properties", Map.of()
                                        )
                                )
                        )
                )
        );

        assertTrue(exception.getMessage().contains("customer"));
        verify(entityIngestionService, never()).upsertEntity(
                anyString(),
                anyString(),
                anyString(),
                anyMap()
        );
    }

    private void schemaRepository(
            EntitySchemaRepository repository,
            String entityType
    ) {
        when(repository.findByInstitutionIdAndName("bank-1", entityType))
                .thenReturn(Optional.of(new EntitySchema(
                        entityType,
                        "bank-1",
                        entityType,
                        entityType,
                        "[]",
                        "[]",
                        Instant.now()
                )));
    }
}
