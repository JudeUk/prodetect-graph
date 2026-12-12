package com.prodetect.backend.rules;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.SchemaRequest;
import com.prodetect.backend.transaction.TransactionFlowConfiguration;
import com.prodetect.backend.transaction.TransactionFlowConfigurationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TransactionRuleServiceTest {

    private TransactionRuleRepository ruleRepository;
    private TransactionFlowConfigurationRepository flowRepository;
    private EntitySchemaRepository entitySchemaRepository;
    private TransactionRuleService service;
    private TransactionFlowConfiguration flow;

    @BeforeEach
    void setUp() {
        ruleRepository = mock(TransactionRuleRepository.class);
        flowRepository = mock(TransactionFlowConfigurationRepository.class);
        entitySchemaRepository = mock(EntitySchemaRepository.class);

        flow = new TransactionFlowConfiguration();
        flow.setInstitutionId("bank-1");
        flow.setName("transfers");
        flow.setSourceEntityType("Customer");
        flow.setTargetEntityType("Merchant");
        flow.setFieldsJson("""
                [{"name":"channelCode","label":"Channel","type":"STRING","required":false}]
                """);
        when(flowRepository.findAllByInstitutionId("bank-1"))
                .thenReturn(List.of(flow));
        when(ruleRepository.save(any(TransactionRule.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service = new TransactionRuleService(
                ruleRepository,
                flowRepository,
                entitySchemaRepository,
                JsonMapper.builder().build()
        );
    }

    @Test
    void createsRuleAgainstConfiguredTransactionField() {
        TransactionRule result = service.create("bank-1", request(
                "transfers",
                new RuleCondition(
                        "TRANSACTION", "channelCode", "CONTAINS", "web",
                        null, null, null
                )
        ));

        assertEquals("bank-1", result.getInstitutionId());
        assertEquals("transfers", result.getFlowName());
        assertEquals("HIGH", result.getSeverity());
        assertEquals(true, result.isEnabled());
        assertEquals(1, service.readConditions(result).size());
    }

    @Test
    void createsRuleAgainstConfiguredAdditionalParticipant() {
        flow.setParticipantsJson("""
                [
                  {"role":"source","entityType":"Customer","required":true,"identifierMapping":"customerId","properties":[],"relationships":[]},
                  {"role":"destination","entityType":"Merchant","required":true,"identifierMapping":"merchantId","properties":[],"relationships":[]},
                  {"role":"device","entityType":"Device","required":true,"identifierMapping":"deviceId","properties":[],"relationships":[]}
                ]
                """);
        when(entitySchemaRepository.findByInstitutionIdAndName(
                "bank-1", "Device"
        )).thenReturn(Optional.of(new EntitySchema(
                "Device",
                "bank-1",
                "Device",
                "Device",
                "[{\"name\":\"riskScore\",\"label\":\"Risk score\",\"type\":\"NUMBER\",\"required\":false,\"unique\":false}]",
                "[]",
                Instant.now()
        )));

        TransactionRule result = service.create("bank-1", request(
                "transfers",
                new RuleCondition(
                        "ENTITY",
                        "riskScore",
                        "GREATER_THAN",
                        8,
                        "Device",
                        "DEVICE",
                        null
                )
        ));

        assertEquals("bank-1", result.getInstitutionId());
        assertEquals("DEVICE",
                service.readConditions(result).getFirst().entityRole());
    }

    @Test
    void rejectsTransactionFieldNotConfiguredForInstitutionFlow() {
        assertThrows(
                IllegalArgumentException.class,
                () -> service.create("bank-1", request(
                        "transfers",
                        new RuleCondition(
                                "TRANSACTION", "secretInternalField", "EXISTS",
                                null, null, null, null
                        )
                ))
        );
        verify(ruleRepository, never()).save(any(TransactionRule.class));
    }

    @Test
    void scopesRuleRetrievalToInstitution() {
        when(ruleRepository.findByInstitutionIdAndId("bank-2", "rule-1"))
                .thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.get("bank-2", "rule-1")
        );
    }

    @Test
    void updatesAndTogglesRuleConfiguration() {
        TransactionRule rule = service.create("bank-1", request(
                "transfers",
                new RuleCondition(
                        "TRANSACTION", "channelCode", "CONTAINS", "web",
                        null, null, null
                )
        ));
        when(ruleRepository.findByInstitutionIdAndId("bank-1", rule.getId()))
                .thenReturn(Optional.of(rule));

        TransactionRule disabled =
                service.setEnabled("bank-1", rule.getId(), false);
        assertEquals(false, disabled.isEnabled());

        TransactionRule updated = service.update(
                "bank-1",
                rule.getId(),
                new TransactionRuleRequest(
                        "Updated channel rule",
                        "transfers",
                        "CRITICAL",
                        "OR",
                        true,
                        List.of(new RuleCondition(
                                "TRANSACTION",
                                "channelCode",
                                "EQUALS",
                                "mobile",
                                null,
                                null,
                                null
                        ))
                )
        );
        assertEquals("Updated channel rule", updated.getName());
        assertEquals("CRITICAL", updated.getSeverity());
        assertEquals("OR", updated.getMatchMode());
        assertEquals(true, updated.isEnabled());
    }

    private TransactionRuleRequest request(String flowName, RuleCondition condition) {
        return new TransactionRuleRequest(
                "High risk channel",
                flowName,
                "HIGH",
                "AND",
                true,
                List.of(condition)
        );
    }
}
