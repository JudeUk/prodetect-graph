package com.prodetect.backend.transaction;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransactionFlowConfigurationServiceTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void createsFlowWithConfiguredParticipatingEntities() throws Exception {
        TransactionFlowConfigurationRepository repository =
                mock(TransactionFlowConfigurationRepository.class);
        EntitySchemaRepository schemaRepository =
                mock(EntitySchemaRepository.class);
        when(repository.findByInstitutionIdAndName("bank-1", "account_wallet"))
                .thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(invocation ->
                invocation.getArgument(0));

        schemaRepository(schemaRepository, "Account",
                "[{\"name\":\"accountId\",\"label\":\"Account ID\",\"type\":\"STRING\",\"required\":true,\"unique\":true}]",
                "[{\"sourceEntity\":\"Account\",\"name\":\"OWNED_BY\",\"targetEntity\":\"Customer\",\"sourceField\":\"customerId\",\"targetField\":\"customerId\"}]");
        schemaRepository(schemaRepository, "Wallet",
                "[{\"name\":\"walletId\",\"label\":\"Wallet ID\",\"type\":\"STRING\",\"required\":true,\"unique\":true}]",
                "[]");
        schemaRepository(schemaRepository, "Customer",
                "[{\"name\":\"customerId\",\"label\":\"Customer ID\",\"type\":\"STRING\",\"required\":true,\"unique\":true}]",
                "[]");

        TransactionFlowConfigurationService service =
                new TransactionFlowConfigurationService(
                        repository,
                        schemaRepository,
                        objectMapper
                );

        TransactionFlowConfiguration flow = service.create(request());

        List<TransactionFlowRequest.ParticipantDefinition> participants =
                objectMapper.readValue(
                        flow.getParticipantsJson(),
                        new TypeReference<List<TransactionFlowRequest.ParticipantDefinition>>() {}
                );
        assertEquals(3, participants.size());
        assertEquals("customer", participants.get(2).role());
        assertEquals("Customer", participants.get(2).entityType());
        assertEquals(List.of("OWNED_BY"),
                participants.get(0).relationships());
    }

    @Test
    void rejectsParticipantPropertyNotInEntitySchema() {
        TransactionFlowConfigurationRepository repository =
                mock(TransactionFlowConfigurationRepository.class);
        EntitySchemaRepository schemaRepository =
                mock(EntitySchemaRepository.class);
        when(repository.findByInstitutionIdAndName("bank-1", "account_wallet"))
                .thenReturn(Optional.empty());
        schemaRepository(schemaRepository, "Account",
                "[{\"name\":\"accountId\",\"label\":\"Account ID\",\"type\":\"STRING\",\"required\":true,\"unique\":true}]",
                "[]");
        schemaRepository(schemaRepository, "Wallet",
                "[{\"name\":\"walletId\",\"label\":\"Wallet ID\",\"type\":\"STRING\",\"required\":true,\"unique\":true}]",
                "[]");

        TransactionFlowConfigurationService service =
                new TransactionFlowConfigurationService(
                        repository,
                        schemaRepository,
                        objectMapper
                );
        TransactionFlowRequest request = request();
        TransactionFlowRequest.ParticipantDefinition source =
                request.participants().getFirst();
        TransactionFlowRequest.ParticipantDefinition invalidSource =
                new TransactionFlowRequest.ParticipantDefinition(
                        source.role(),
                        source.entityType(),
                        source.required(),
                        source.identifierMapping(),
                        List.of(new TransactionFlowRequest.ParticipantPropertyDefinition(
                                "unknownField", true
                        )),
                        source.relationships()
                );
        TransactionFlowRequest invalidRequest = new TransactionFlowRequest(
                request.institutionId(),
                request.name(),
                request.label(),
                request.sourceEntityType(),
                request.targetEntityType(),
                request.mappings(),
                request.fields(),
                List.of(invalidSource, request.participants().get(1))
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(invalidRequest)
        );
    }

    private TransactionFlowRequest request() {
        return new TransactionFlowRequest(
                "bank-1",
                "account_wallet",
                "Account to Wallet",
                "Account",
                "Wallet",
                new TransactionFlowRequest.FieldMappings(
                        "transactionId",
                        "sourceEntityId",
                        "targetEntityId",
                        "amount",
                        "currency",
                        "transactionDate",
                        null,
                        null,
                        null
                ),
                List.of(),
                List.of(
                        new TransactionFlowRequest.ParticipantDefinition(
                                "source",
                                "Account",
                                true,
                                "accountId",
                                List.of(new TransactionFlowRequest.ParticipantPropertyDefinition(
                                        "accountId", true
                                )),
                                List.of("OWNED_BY")
                        ),
                        new TransactionFlowRequest.ParticipantDefinition(
                                "destination",
                                "Wallet",
                                true,
                                "walletId",
                                List.of(),
                                List.of()
                        ),
                        new TransactionFlowRequest.ParticipantDefinition(
                                "customer",
                                "Customer",
                                true,
                                "customerId",
                                List.of(),
                                List.of()
                        )
                )
        );
    }

    private void schemaRepository(
            EntitySchemaRepository repository,
            String name,
            String fields,
            String relationships
    ) {
        when(repository.findByInstitutionIdAndName("bank-1", name))
                .thenReturn(Optional.of(new EntitySchema(
                        name,
                        "bank-1",
                        name,
                        name,
                        fields,
                        relationships,
                        Instant.now()
                )));
    }
}
