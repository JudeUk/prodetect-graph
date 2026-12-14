package com.prodetect.backend.rules;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.SchemaRequest;
import com.prodetect.backend.transaction.TransactionFlowConfiguration;
import com.prodetect.backend.transaction.TransactionFlowConfigurationRepository;
import com.prodetect.backend.transaction.TransactionFlowRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class TransactionRuleService {

    private static final Set<String> DATA_SOURCES = Set.of("TRANSACTION", "ENTITY");
    private static final Set<String> OPERATORS = Set.of(
            "EQUALS", "NOT_EQUALS", "GREATER_THAN", "GREATER_THAN_OR_EQUAL",
            "LESS_THAN", "LESS_THAN_OR_EQUAL", "CONTAINS", "IN", "EXISTS",
            "NOT_EXISTS"
    );
    private static final Set<String> MATCH_MODES = Set.of("AND", "OR");
    private static final Set<String> SEVERITIES =
            Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");
    private final TransactionRuleRepository ruleRepository;
    private final TransactionFlowConfigurationRepository flowRepository;
    private final EntitySchemaRepository entitySchemaRepository;
    private final ObjectMapper objectMapper;

    public TransactionRuleService(
            TransactionRuleRepository ruleRepository,
            TransactionFlowConfigurationRepository flowRepository,
            EntitySchemaRepository entitySchemaRepository,
            ObjectMapper objectMapper
    ) {
        this.ruleRepository = ruleRepository;
        this.flowRepository = flowRepository;
        this.entitySchemaRepository = entitySchemaRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public TransactionRule create(String institutionId, TransactionRuleRequest request) {
        validateRequest(institutionId, request);
        String now = Instant.now().toString();
        TransactionRule rule = new TransactionRule();
        rule.setId(UUID.randomUUID().toString());
        rule.setInstitutionId(institutionId);
        applyRequest(rule, request);
        rule.setCreatedAt(now);
        rule.setUpdatedAt(now);
        return ruleRepository.save(rule);
    }

    @Transactional(readOnly = true)
    public List<TransactionRule> list(String institutionId) {
        return ruleRepository.findAllByInstitutionId(institutionId);
    }

    @Transactional(readOnly = true)
    public TransactionRule get(String institutionId, String ruleId) {
        return findRule(institutionId, ruleId);
    }

    @Transactional
    public TransactionRule update(
            String institutionId,
            String ruleId,
            TransactionRuleRequest request
    ) {
        validateRequest(institutionId, request);
        TransactionRule rule = findRule(institutionId, ruleId);
        applyRequest(rule, request);
        rule.setUpdatedAt(Instant.now().toString());
        return ruleRepository.save(rule);
    }

    @Transactional
    public TransactionRule setEnabled(
            String institutionId,
            String ruleId,
            boolean enabled
    ) {
        TransactionRule rule = findRule(institutionId, ruleId);
        rule.setEnabled(enabled);
        rule.setUpdatedAt(Instant.now().toString());
        return ruleRepository.save(rule);
    }

    @Transactional
    public void delete(String institutionId, String ruleId) {
        ruleRepository.delete(findRule(institutionId, ruleId));
    }

    public List<RuleCondition> readConditions(TransactionRule rule) {
        try {
            return objectMapper.readValue(
                    rule.getConditionsJson(),
                    new TypeReference<List<RuleCondition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not read rule conditions: " + rule.getId(),
                    e
            );
        }
    }

    private void validateRequest(
            String institutionId,
            TransactionRuleRequest request
    ) {
        String matchMode = normalize(request.matchMode());
        if (!MATCH_MODES.contains(matchMode)) {
            throw new IllegalArgumentException("Match mode must be AND or OR.");
        }
        if (!SEVERITIES.contains(normalize(request.severity()))) {
            throw new IllegalArgumentException(
                    "Severity must be LOW, MEDIUM, HIGH, or CRITICAL."
            );
        }

        List<TransactionFlowConfiguration> flows =
                flowRepository.findAllByInstitutionId(institutionId);
        if (request.flowName() != null && !request.flowName().isBlank()) {
            flows = flows.stream()
                    .filter(flow -> flow.getName().equals(request.flowName()))
                    .toList();
            if (flows.isEmpty()) {
                throw new IllegalArgumentException(
                        "Transaction flow configuration not found: "
                                + request.flowName()
                );
            }
        }

        Set<String> flowNames = new HashSet<>();
        for (TransactionFlowConfiguration flow : flows) {
            flowNames.add(flow.getName());
        }

        for (RuleCondition condition : request.conditions()) {
            validateCondition(institutionId, condition, flows);
        }

        if (request.flowName() != null && !request.flowName().isBlank()
                && !flowNames.contains(request.flowName())) {
            throw new IllegalArgumentException(
                    "Transaction flow configuration not found: "
                            + request.flowName()
            );
        }
    }

    private void validateCondition(
            String institutionId,
            RuleCondition condition,
            List<TransactionFlowConfiguration> flows
    ) {
        String dataSource = normalize(condition.dataSource());
        String operator = normalize(condition.operator());
        if (!DATA_SOURCES.contains(dataSource)) {
            throw new IllegalArgumentException(
                    "Condition data source must be TRANSACTION or ENTITY."
            );
        }
        if (!OPERATORS.contains(operator)) {
            throw new IllegalArgumentException(
                    "Unsupported condition operator: " + condition.operator()
            );
        }
        if (operator.equals("IN")
                && !(condition.value() instanceof List<?>)) {
            throw new IllegalArgumentException(
                    "IN conditions require an array value."
            );
        }
        if (operator.equals("CONTAINS") && condition.value() == null) {
            throw new IllegalArgumentException(
                    "CONTAINS conditions require a value."
            );
        }

        if (dataSource.equals("TRANSACTION")) {
            List<String> types = flows.stream()
                    .map(flow -> transactionFieldType(flow, condition.field()))
                    .filter(type -> type != null)
                    .distinct()
                    .toList();
            if (types.isEmpty()) {
                throw new IllegalArgumentException(
                        "Transaction condition field is not configured: "
                                + condition.field()
                );
            }
            if (types.size() > 1) {
                throw new IllegalArgumentException(
                        "Transaction condition field has different types across flows; "
                                + "associate the rule with a transaction flow."
                );
            }
            validateConditionValue(condition, types.getFirst());
            return;
        }

        if (condition.entityType() == null || condition.entityType().isBlank()) {
            throw new IllegalArgumentException(
                    "ENTITY conditions require entityType."
            );
        }
        if (condition.entityRole() == null
                || condition.entityRole().isBlank()) {
            throw new IllegalArgumentException(
                    "ENTITY conditions require a configured entity role."
            );
        }

        EntitySchema schema = entitySchemaRepository
                .findByInstitutionIdAndName(institutionId, condition.entityType())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Entity schema not found: " + condition.entityType()
                ));
        SchemaRequest.FieldDefinition entityField = readEntityFields(schema).stream()
                .filter(field -> field.name().equals(condition.field()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Entity condition field is not configured: "
                                + condition.entityType() + "." + condition.field()
                ));
        validateConditionValue(condition, entityField.type());

        String role = normalize(condition.entityRole());
        if (role.equals("SOURCE") && flows.stream().noneMatch(flow ->
                flow.getSourceEntityType().equals(condition.entityType()))) {
            throw new IllegalArgumentException(
                    "Entity type is not a source in the selected transaction flow."
            );
        }
        if (role.equals("TARGET") && flows.stream().noneMatch(flow ->
                flow.getTargetEntityType().equals(condition.entityType()))) {
            throw new IllegalArgumentException(
                    "Entity type is not a target in the selected transaction flow."
            );
        }
        if (role.equals("RELATED")) {
            if (condition.relationshipType() == null
                    || condition.relationshipType().isBlank()) {
                throw new IllegalArgumentException(
                        "RELATED entity conditions require relationshipType."
                );
            }
            if (!relationshipExists(institutionId, flows, condition)) {
                throw new IllegalArgumentException(
                        "Configured relationship not found for related entity condition."
                );
            }
        }
        if (!Set.of("SOURCE", "TARGET", "RELATED").contains(role)
                && !participantRoleExists(flows, role, condition.entityType())) {
            throw new IllegalArgumentException(
                    "Entity role is not configured in the selected transaction flow."
            );
        }
    }

    private boolean participantRoleExists(
            List<TransactionFlowConfiguration> flows,
            String role,
            String entityType
    ) {
        for (TransactionFlowConfiguration flow : flows) {
            for (TransactionFlowRequest.ParticipantDefinition participant :
                    readParticipants(flow)) {
                if (participant.role().equalsIgnoreCase(role)
                        && participant.entityType().equals(entityType)) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<TransactionFlowRequest.ParticipantDefinition> readParticipants(
            TransactionFlowConfiguration flow
    ) {
        if (flow.getParticipantsJson() == null
                || flow.getParticipantsJson().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(
                    flow.getParticipantsJson(),
                    new TypeReference<List<TransactionFlowRequest.ParticipantDefinition>>() {}
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not read transaction flow participants.",
                    exception
            );
        }
    }

    private boolean relationshipExists(
            String institutionId,
            List<TransactionFlowConfiguration> flows,
            RuleCondition condition
    ) {
        Set<String> endpointEntities = new HashSet<>();
        for (TransactionFlowConfiguration flow : flows) {
            endpointEntities.add(flow.getSourceEntityType());
            endpointEntities.add(flow.getTargetEntityType());
        }

        for (String endpoint : endpointEntities) {
            EntitySchema schema = entitySchemaRepository
                    .findByInstitutionIdAndName(institutionId, endpoint)
                    .orElse(null);
            if (schema == null || schema.getRelationshipsJson() == null) {
                continue;
            }
            try {
                List<SchemaRequest.RelationshipDefinition> definitions =
                        objectMapper.readValue(
                                schema.getRelationshipsJson(),
                                new TypeReference<List<SchemaRequest.RelationshipDefinition>>() {}
                        );
                boolean found = definitions.stream().anyMatch(definition ->
                        definition.name().equals(condition.relationshipType())
                                && ((endpoint.equals(definition.sourceEntity())
                                && definition.targetEntity().equals(condition.entityType()))
                                || (definition.targetEntity().equals(endpoint)
                                && condition.entityType().equals(definition.sourceEntity())))
                );
                if (found) {
                    return true;
                }
            } catch (Exception e) {
                throw new IllegalStateException(
                        "Could not read relationship definitions for " + endpoint,
                        e
                );
            }
        }
        return false;
    }

    private String transactionFieldType(
            TransactionFlowConfiguration flow,
            String fieldName
    ) {
        String standardType = switch (fieldName) {
            case "amount" -> "NUMBER";
            case "transactionDate" -> "DATE";
            case "transactionId", "sourceEntityType", "sourceEntityId",
                 "targetEntityType", "targetEntityId", "currency", "status",
                 "channel", "reference", "flowName" -> "STRING";
            default -> null;
        };
        if (standardType != null) {
            return standardType;
        }
        try {
            List<TransactionFlowRequest.FieldDefinition> customFields =
                    objectMapper.readValue(
                            flow.getFieldsJson(),
                            new TypeReference<List<TransactionFlowRequest.FieldDefinition>>() {}
                    );
            return customFields.stream()
                    .filter(field -> field.name().equals(fieldName))
                    .map(TransactionFlowRequest.FieldDefinition::type)
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not read transaction flow fields: " + flow.getName(),
                    e
            );
        }
    }

    private void validateConditionValue(RuleCondition condition, String fieldType) {
        String operator = normalize(condition.operator());
        if (operator.equals("EXISTS") || operator.equals("NOT_EXISTS")) {
            return;
        }

        if (condition.value() == null) {
            throw new IllegalArgumentException(
                    operator + " conditions require a value."
            );
        }
        if (operator.equals("CONTAINS") && !fieldType.equalsIgnoreCase("STRING")) {
            throw new IllegalArgumentException(
                    "CONTAINS is supported for STRING fields."
            );
        }
        if (Set.of("GREATER_THAN", "GREATER_THAN_OR_EQUAL", "LESS_THAN",
                "LESS_THAN_OR_EQUAL").contains(operator)
                && !Set.of("NUMBER", "STRING", "DATE")
                .contains(fieldType.toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException(
                    "Ordered comparison is not supported for " + fieldType + " fields."
            );
        }

        List<?> values = operator.equals("IN")
                ? (List<?>) condition.value()
                : List.of(condition.value());
        for (Object value : values) {
            boolean valid = switch (fieldType.toUpperCase(Locale.ROOT)) {
                case "STRING", "DATE" -> value instanceof String;
                case "NUMBER" -> value instanceof Number;
                case "BOOLEAN" -> value instanceof Boolean;
                default -> false;
            };
            if (!valid) {
                throw new IllegalArgumentException(
                        "Condition value type does not match configured field type "
                                + fieldType + "."
                );
            }
        }
    }

    private List<SchemaRequest.FieldDefinition> readEntityFields(EntitySchema schema) {
        try {
            return objectMapper.readValue(
                    schema.getFieldsJson(),
                    new TypeReference<List<SchemaRequest.FieldDefinition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not read entity fields: " + schema.getName(),
                    e
            );
        }
    }

    private TransactionRule findRule(String institutionId, String ruleId) {
        return ruleRepository.findByInstitutionIdAndId(institutionId, ruleId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Rule not found: " + ruleId
                ));
    }

    private void applyRequest(
            TransactionRule rule,
            TransactionRuleRequest request
    ) {
        rule.setName(request.name().trim());
        rule.setFlowName(request.flowName() == null || request.flowName().isBlank()
                ? null
                : request.flowName().trim());
        rule.setSeverity(normalize(request.severity()));
        rule.setMatchMode(normalize(request.matchMode()));
        rule.setEnabled(request.enabled());
        rule.setConditionsJson(objectMapper.writeValueAsString(request.conditions()));
    }

    private String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }
}
