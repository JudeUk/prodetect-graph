package com.prodetect.backend.rules;

import com.prodetect.backend.transaction.TransactionFlowConfiguration;
import com.prodetect.backend.transaction.TransactionFlowConfigurationRepository;
import com.prodetect.backend.transaction.TransactionFlowRequest;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class RuleEvaluationService {

    private final TransactionRuleRepository ruleRepository;
    private final TransactionRuleService ruleService;
    private final TransactionFlowConfigurationRepository flowRepository;
    private final AlertService alertService;
    private final Neo4jClient neo4jClient;
    private final ObjectMapper objectMapper;

    public RuleEvaluationService(
            TransactionRuleRepository ruleRepository,
            TransactionRuleService ruleService,
            TransactionFlowConfigurationRepository flowRepository,
            AlertService alertService,
            Neo4jClient neo4jClient,
            ObjectMapper objectMapper
    ) {
        this.ruleRepository = ruleRepository;
        this.ruleService = ruleService;
        this.flowRepository = flowRepository;
        this.alertService = alertService;
        this.neo4jClient = neo4jClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public List<Map<String, Object>> evaluatePersistedTransaction(
            String institutionId,
            String flowName,
            String transactionId
    ) {
        Map<String, Object> context = loadTransaction(
                institutionId,
                flowName,
                transactionId
        );
        Map<String, Object> transaction = mapValue(context.get("transaction"));
        Map<String, Object> source = mapValue(context.get("source"));
        Map<String, Object> target = mapValue(context.get("target"));
        Map<String, Map<String, Object>> participantEntities =
                readParticipantEntities(context.get("participants"));
        return evaluateRules(institutionId, flowName, transactionId,
                transaction, source, target, participantEntities, true);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> testRule(
            String institutionId,
            String ruleId,
            RuleTestRequest request
    ) {
        TransactionRule rule = ruleService.get(institutionId, ruleId);
        if (rule.getFlowName() != null
                && !rule.getFlowName().equals(request.flowName())) {
            throw new IllegalArgumentException(
                    "Rule is not configured for transaction flow: "
                            + request.flowName()
            );
        }

        TransactionFlowConfiguration flow = flowRepository
                .findByInstitutionIdAndName(institutionId, request.flowName())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Transaction flow configuration not found: "
                                + request.flowName()
                ));

        Map<String, Object> transaction = normalizeSample(
                institutionId,
                flow,
                request.transaction()
        );
        Map<String, Object> source = findEntity(
                institutionId,
                flow.getSourceEntityType(),
                String.valueOf(transaction.get("sourceEntityId"))
        );
        Map<String, Object> target = findEntity(
                institutionId,
                flow.getTargetEntityType(),
                String.valueOf(transaction.get("targetEntityId"))
        );
        Map<String, Map<String, Object>> participantEntities =
                testParticipantEntities(
                        institutionId,
                        flow,
                        request.entities(),
                        source,
                        target
                );

        RuleMatch match = evaluateRule(
                rule,
                request.flowName(),
                String.valueOf(transaction.get("transactionId")),
                transaction,
                source,
                target,
                participantEntities
        );
        return Map.of(
                "ruleId", rule.getId(),
                "ruleName", rule.getName(),
                "matched", match.matched(),
                "matchReason", match.reason(),
                "evidence", match.evidence()
        );
    }

    private List<Map<String, Object>> evaluateRules(
            String institutionId,
            String flowName,
            String transactionId,
            Map<String, Object> transaction,
            Map<String, Object> source,
            Map<String, Object> target,
            Map<String, Map<String, Object>> participantEntities,
            boolean createAlerts
    ) {
        List<Map<String, Object>> generated = new ArrayList<>();
        for (TransactionRule rule :
                ruleRepository.findAllByInstitutionIdAndEnabledTrue(institutionId)) {
            if (rule.getFlowName() != null && !rule.getFlowName().equals(flowName)) {
                continue;
            }

            RuleMatch match = evaluateRule(
                    rule,
                    flowName,
                    transactionId,
                    transaction,
                    source,
                    target,
                    participantEntities
            );
            if (match.matched() && createAlerts) {
                generated.add(alertService.createIfAbsent(
                        rule,
                        transactionId,
                        flowName,
                        match.reason(),
                        match.evidence()
                ));
            }
        }
        return generated;
    }

    private RuleMatch evaluateRule(
            TransactionRule rule,
            String flowName,
            String transactionId,
            Map<String, Object> transaction,
            Map<String, Object> source,
            Map<String, Object> target,
            Map<String, Map<String, Object>> participantEntities
    ) {
        List<RuleCondition> conditions = ruleService.readConditions(rule);
        List<Map<String, Object>> evidence = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        int matches = 0;

        for (RuleCondition condition : conditions) {
            List<EntityCandidate> candidates = candidates(
                    rule.getInstitutionId(),
                    condition,
                    source,
                    target,
                    participantEntities
            );
            boolean conditionMatched = false;
            for (EntityCandidate candidate : candidates) {
                Map<String, Object> properties = condition.dataSource()
                        .equalsIgnoreCase("TRANSACTION")
                        ? transaction
                        : candidate.properties();
                boolean exists = properties.containsKey(condition.field())
                        && properties.get(condition.field()) != null;
                Object actual = properties.get(condition.field());
                if (!testOperator(
                        normalize(condition.operator()),
                        actual,
                        condition.value(),
                        exists
                )) {
                    continue;
                }

                conditionMatched = true;
                Map<String, Object> item = new HashMap<>();
                item.put("dataSource", normalize(condition.dataSource()));
                item.put("field", condition.field());
                item.put("operator", normalize(condition.operator()));
                item.put("actual", actual);
                item.put("expected", condition.value());
                if (candidate.entityType() != null) {
                    item.put("entityType", candidate.entityType());
                    item.put("entityId", candidate.entityId());
                }
                evidence.add(item);
            }
            if (conditionMatched) {
                matches++;
                reasons.add(condition.dataSource() + "." + condition.field()
                        + " " + condition.operator() + " matched");
            }
        }

        boolean matched = normalize(rule.getMatchMode()).equals("AND")
                ? matches == conditions.size()
                : matches > 0;
        String reason = matched
                ? String.join(normalize(rule.getMatchMode()).equals("AND")
                        ? " AND " : " OR ", reasons)
                : "Rule conditions did not match.";
        return new RuleMatch(
                rule.getId(),
                rule.getName(),
                flowName,
                transactionId,
                matched,
                reason,
                matched ? evidence : List.of()
        );
    }

    private List<EntityCandidate> candidates(
            String institutionId,
            RuleCondition condition,
            Map<String, Object> source,
            Map<String, Object> target,
            Map<String, Map<String, Object>> participantEntities
    ) {
        if (condition.dataSource().equalsIgnoreCase("TRANSACTION")) {
            return List.of(new EntityCandidate(null, null, Map.of()));
        }

        String role = normalize(condition.entityRole());
        if (role.equals("SOURCE")) {
            return candidateIfType(source, condition.entityType());
        }
        if (role.equals("TARGET")) {
            return candidateIfType(target, condition.entityType());
        }
        if (!role.equals("RELATED")) {
            Map<String, Object> participant = participantEntities.entrySet()
                    .stream()
                    .filter(entry -> entry.getKey().equalsIgnoreCase(role))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
            if (participant == null) {
                return List.of();
            }
            return candidateIfType(participant, condition.entityType());
        }
        return findRelatedCandidates(
                institutionId,
                condition,
                source,
                target
        );
    }

    private List<EntityCandidate> findRelatedCandidates(
            String institutionId,
            RuleCondition condition,
            Map<String, Object> source,
            Map<String, Object> target
    ) {
        String cypher = """
                MATCH (anchor:Entity)
                WHERE anchor.institutionId = $institutionId
                    AND (
                        (anchor.entityType = $sourceEntityType
                            AND anchor.entityId = $sourceEntityId)
                        OR
                        (anchor.entityType = $targetEntityType
                            AND anchor.entityId = $targetEntityId)
                    )
                MATCH (anchor)-[relationship:RELATED_TO]-(related:Entity {
                    institutionId: $institutionId,
                    entityType: $entityType
                })
                WHERE relationship.institutionId = $institutionId
                    AND relationship.relationshipType = $relationshipType
                RETURN DISTINCT properties(related) AS entity
                """;
        Map<String, Object> params = new HashMap<>();
        params.put("institutionId", institutionId);
        params.put("sourceEntityType", source.get("entityType"));
        params.put("sourceEntityId", source.get("entityId"));
        params.put("targetEntityType", target.get("entityType"));
        params.put("targetEntityId", target.get("entityId"));
        params.put("entityType", condition.entityType());
        params.put("relationshipType", condition.relationshipType());

        List<EntityCandidate> related = neo4jClient.query(cypher)
                .bindAll(params)
                .fetch()
                .all()
                .stream()
                .map(row -> {
                    Map<String, Object> entity = mapValue(row.get("entity"));
                    return new EntityCandidate(
                            String.valueOf(entity.get("entityType")),
                            String.valueOf(entity.get("entityId")),
                            entity
                    );
                })
                .toList();
        return related.isEmpty()
                ? List.of(new EntityCandidate(
                        condition.entityType(),
                        null,
                        Map.of()
                ))
                : related;
    }

    private List<EntityCandidate> candidateIfType(
            Map<String, Object> entity,
            String expectedType
    ) {
        if (!expectedType.equals(entity.get("entityType"))) {
            return List.of();
        }
        return List.of(new EntityCandidate(
                expectedType,
                String.valueOf(entity.get("entityId")),
                entity
        ));
    }

    private Map<String, Object> loadTransaction(
            String institutionId,
            String flowName,
            String transactionId
    ) {
        String cypher = """
                MATCH (tx:Transaction {
                    institutionId: $institutionId,
                    flowName: $flowName,
                    transactionId: $transactionId
                })
                MATCH (tx)-[:FROM_ENTITY]->(source:Entity)
                MATCH (tx)-[:TO_ENTITY]->(target:Entity)
                OPTIONAL MATCH (tx)-[participation:PARTICIPATES_AS]->(participant:Entity)
                RETURN properties(tx) AS transaction,
                       properties(source) AS source,
                       properties(target) AS target,
                       collect({
                           role: participation.role,
                           entity: properties(participant)
                       }) AS participants
                """;
        return neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "flowName", flowName,
                        "transactionId", transactionId
                ))
                .fetch()
                .one()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Transaction for rule evaluation was not found."
                ));
    }

    private Map<String, Map<String, Object>> readParticipantEntities(
            Object value
    ) {
        if (!(value instanceof List<?> items)) {
            return Map.of();
        }
        Map<String, Map<String, Object>> participants = new HashMap<>();
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> entry)
                    || entry.get("role") == null
                    || !(entry.get("entity") instanceof Map<?, ?> entity)) {
                continue;
            }
            Map<String, Object> properties = mapValue(entity);
            participants.put(String.valueOf(entry.get("role")), properties);
        }
        return participants;
    }

    private Map<String, Map<String, Object>> testParticipantEntities(
            String institutionId,
            TransactionFlowConfiguration flow,
            Map<String, Object> entities,
            Map<String, Object> source,
            Map<String, Object> target
    ) {
        Map<String, Map<String, Object>> result = new HashMap<>();
        result.put("source", source);
        result.put("destination", target);
        Map<String, Object> suppliedEntities =
                entities == null ? Map.of() : entities;

        List<TransactionFlowRequest.ParticipantDefinition> participants =
                readParticipants(flow);
        for (TransactionFlowRequest.ParticipantDefinition participant :
                participants) {
            if (participant.role().equals("source")
                    || participant.role().equals("destination")) {
                continue;
            }
            Object supplied = suppliedEntities.get(participant.role());
            if (supplied instanceof Map<?, ?> entityRequest) {
                Map<String, Object> entity = mapValue(entityRequest.get("properties"));
                entity.put("entityType", entityRequest.get("entityType"));
                entity.put("entityId", entityRequest.get("entityId"));
                result.put(participant.role(), entity);
            } else {
                String entityId = String.valueOf(
                        suppliedEntities.get(participant.role())
                );
                result.put(
                        participant.role(),
                        findEntity(
                                institutionId,
                                participant.entityType(),
                                entityId
                        )
                );
            }
        }
        return result;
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

    private Map<String, Object> findEntity(
            String institutionId,
            String entityType,
            String entityId
    ) {
        String cypher = """
                MATCH (entity:Entity {
                    institutionId: $institutionId,
                    entityType: $entityType,
                    entityId: $entityId
                })
                RETURN properties(entity) AS entity
                """;
        return neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "entityType", entityType,
                        "entityId", entityId
                ))
                .fetch()
                .one()
                .map(row -> mapValue(row.get("entity")))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Sample transaction entity was not found."
                ));
    }

    private Map<String, Object> normalizeSample(
            String institutionId,
            TransactionFlowConfiguration flow,
            Map<String, Object> sample
    ) {
        TransactionFlowRequest.FieldMappings mappings;
        List<TransactionFlowRequest.FieldDefinition> fields;
        try {
            mappings = objectMapper.readValue(
                    flow.getMappingsJson(),
                    TransactionFlowRequest.FieldMappings.class
            );
            fields = objectMapper.readValue(
                    flow.getFieldsJson(),
                    new TypeReference<List<TransactionFlowRequest.FieldDefinition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not read transaction flow configuration.",
                    e
            );
        }

        Map<String, Object> transaction = new HashMap<>();
        transaction.put("institutionId", institutionId);
        transaction.put("flowName", flow.getName());
        transaction.put("transactionId", sample.getOrDefault(
                mappings.transactionId(), sample.getOrDefault("transactionId", "rule-test-" + UUID.randomUUID())));
        transaction.put("sourceEntityType", flow.getSourceEntityType());
        transaction.put("targetEntityType", flow.getTargetEntityType());
        transaction.put("sourceEntityId", mappedValue(sample, mappings.sourceEntityId(), "sourceEntityId"));
        transaction.put("targetEntityId", mappedValue(sample, mappings.targetEntityId(), "targetEntityId"));
        transaction.put("amount", mappedValue(sample, mappings.amount(), "amount"));
        transaction.put("currency", mappedValue(sample, mappings.currency(), "currency"));
        transaction.put("transactionDate", mappedValue(
                sample, mappings.transactionDate(), "transactionDate"));
        putOptional(transaction, sample, mappings.status(), "status");
        putOptional(transaction, sample, mappings.channel(), "channel");
        putOptional(transaction, sample, mappings.reference(), "reference");
        for (TransactionFlowRequest.FieldDefinition field : fields) {
            if (sample.containsKey(field.name())) {
                transaction.put(field.name(), sample.get(field.name()));
            }
        }
        if (transaction.get("sourceEntityId") == null
                || transaction.get("targetEntityId") == null) {
            throw new IllegalArgumentException(
                    "Rule test transaction must include source and target entity IDs."
            );
        }
        return transaction;
    }

    private Object mappedValue(
            Map<String, Object> sample,
            String mappedField,
            String canonicalField
    ) {
        return sample.containsKey(mappedField)
                ? sample.get(mappedField)
                : sample.get(canonicalField);
    }

    private void putOptional(
            Map<String, Object> transaction,
            Map<String, Object> sample,
            String mappedField,
            String property
    ) {
        if (mappedField != null) {
            Object value = mappedValue(sample, mappedField, property);
            if (value != null) {
                transaction.put(property, value);
            }
        }
    }

    private boolean testOperator(
            String operator,
            Object actual,
            Object expected,
            boolean exists
    ) {
        return switch (operator) {
            case "EXISTS" -> exists;
            case "NOT_EXISTS" -> !exists;
            case "EQUALS" -> exists && equalsValue(actual, expected);
            case "NOT_EQUALS" -> exists && !equalsValue(actual, expected);
            case "GREATER_THAN" -> compare(actual, expected) > 0;
            case "GREATER_THAN_OR_EQUAL" -> compare(actual, expected) >= 0;
            case "LESS_THAN" -> compare(actual, expected) < 0;
            case "LESS_THAN_OR_EQUAL" -> compare(actual, expected) <= 0;
            case "CONTAINS" -> contains(actual, expected);
            case "IN" -> expected instanceof List<?> values
                    && values.stream().anyMatch(value -> equalsValue(actual, value));
            default -> throw new IllegalArgumentException(
                    "Unsupported condition operator: " + operator
            );
        };
    }

    private boolean equalsValue(Object left, Object right) {
        if (left instanceof Number leftNumber && right instanceof Number rightNumber) {
            return new BigDecimal(leftNumber.toString())
                    .compareTo(new BigDecimal(rightNumber.toString())) == 0;
        }
        Instant leftInstant = asInstant(left);
        Instant rightInstant = asInstant(right);
        if (leftInstant != null || rightInstant != null) {
            return leftInstant != null && leftInstant.equals(rightInstant);
        }
        return left != null && left.equals(right);
    }

    private int compare(Object actual, Object expected) {
        if (actual instanceof Number actualNumber
                && expected instanceof Number expectedNumber) {
            return new BigDecimal(actualNumber.toString())
                    .compareTo(new BigDecimal(expectedNumber.toString()));
        }
        Instant actualInstant = asInstant(actual);
        Instant expectedInstant = asInstant(expected);
        if (actualInstant != null && expectedInstant != null) {
            return actualInstant.compareTo(expectedInstant);
        }
        if (actual instanceof String actualString
                && expected instanceof String expectedString) {
            return actualString.compareTo(expectedString);
        }
        throw new IllegalArgumentException(
                "Ordered comparisons require values of matching numeric or string types."
        );
    }

    private Instant asInstant(Object value) {
        try {
            if (value instanceof Instant instant) {
                return instant;
            }
            if (value instanceof ZonedDateTime dateTime) {
                return dateTime.toInstant();
            }
            if (value instanceof OffsetDateTime dateTime) {
                return dateTime.toInstant();
            }
            if (value instanceof LocalDateTime dateTime) {
                return dateTime.toInstant(ZoneOffset.UTC);
            }
            if (value instanceof LocalDate date) {
                return date.atStartOfDay().toInstant(ZoneOffset.UTC);
            }
            if (value instanceof String text) {
                try {
                    return Instant.parse(text);
                } catch (Exception ignored) {
                    try {
                        return OffsetDateTime.parse(text).toInstant();
                    } catch (Exception ignoredOffset) {
                        try {
                            return ZonedDateTime.parse(text).toInstant();
                        } catch (Exception ignoredZoned) {
                            return LocalDate.parse(text)
                                    .atStartOfDay()
                                    .toInstant(ZoneOffset.UTC);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private boolean contains(Object actual, Object expected) {
        if (actual instanceof String text && expected instanceof String part) {
            return text.contains(part);
        }
        if (actual instanceof List<?> values) {
            return values.stream().anyMatch(value -> equalsValue(value, expected));
        }
        return false;
    }

    private Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new HashMap<>();
            map.forEach((key, entry) -> result.put(String.valueOf(key), entry));
            return result;
        }
        throw new IllegalStateException("Unexpected rule evaluation result.");
    }

    private String normalize(String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private record EntityCandidate(
            String entityType,
            String entityId,
            Map<String, Object> properties
    ) {}

    private record RuleMatch(
            String ruleId,
            String ruleName,
            String flowName,
            String transactionId,
            boolean matched,
            String reason,
            List<Map<String, Object>> evidence
    ) {}
}
