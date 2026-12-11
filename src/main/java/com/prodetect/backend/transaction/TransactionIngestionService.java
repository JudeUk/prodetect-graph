
package com.prodetect.backend.transaction;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.rules.RuleEvaluationService;

import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class TransactionIngestionService {

    private static final Pattern SAFE_NAME =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    private static final Set<String> RESERVED_PROPERTIES = Set.of(
            "institutionId",
            "transactionId",
            "sourceEntityType",
            "sourceEntityId",
            "targetEntityType",
            "targetEntityId",
            "amount",
            "currency",
            "transactionDate",
            "status",
            "channel",
            "reference",
            "flowName",
            "createdAt",
            "updatedAt"
    );

    private final TransactionFlowConfigurationRepository flowRepository;
    private final EntitySchemaRepository entitySchemaRepository;
    private final Neo4jClient neo4jClient;
    private final ObjectMapper objectMapper;
    private final RuleEvaluationService ruleEvaluationService;

    public TransactionIngestionService(
            TransactionFlowConfigurationRepository flowRepository,
            EntitySchemaRepository entitySchemaRepository,
            Neo4jClient neo4jClient,
            ObjectMapper objectMapper,
            RuleEvaluationService ruleEvaluationService
    ) {
        this.flowRepository = flowRepository;
        this.entitySchemaRepository = entitySchemaRepository;
        this.neo4jClient = neo4jClient;
        this.objectMapper = objectMapper;
        this.ruleEvaluationService = ruleEvaluationService;
    }

    @Transactional
    public Map<String, Object> ingest(
            String institutionId,
            String flowName,
            Map<String, Object> payload
    ) {
        if (payload == null || payload.isEmpty()) {
            throw new IllegalArgumentException(
                    "Transaction payload cannot be empty."
            );
        }

        TransactionFlowConfiguration flow = flowRepository
                .findByInstitutionIdAndName(institutionId, flowName)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Transaction flow configuration not found."
                ));

        TransactionFlowRequest.FieldMappings mappings =
                readMappings(flow.getMappingsJson());

        List<TransactionFlowRequest.FieldDefinition> fields =
                readFields(flow.getFieldsJson());

        validatePayloadKeys(payload, mappings, fields);

        String transactionId = requiredString(
                payload, mappings.transactionId()
        );

        String sourceEntityId = requiredString(
                payload, mappings.sourceEntityId()
        );

        String targetEntityId = requiredString(
                payload, mappings.targetEntityId()
        );

        String currency = requiredString(
                payload, mappings.currency()
        );

        BigDecimal amount = requiredAmount(
                payload, mappings.amount()
        );

        Instant transactionDate = requiredDate(
                payload, mappings.transactionDate()
        );

        Map<String, Object> properties = new HashMap<>();

        properties.put("institutionId", institutionId);
        properties.put("transactionId", transactionId);
        properties.put("flowName", flowName);

        properties.put("sourceEntityType", flow.getSourceEntityType());
        properties.put("sourceEntityId", sourceEntityId);

        properties.put("targetEntityType", flow.getTargetEntityType());
        properties.put("targetEntityId", targetEntityId);

        properties.put("amount", amount);
        properties.put("currency", currency);
        properties.put("transactionDate", transactionDate.toString());

        addOptionalProperty(
                properties, "status", payload, mappings.status()
        );

        addOptionalProperty(
                properties, "channel", payload, mappings.channel()
        );

        addOptionalProperty(
                properties, "reference", payload, mappings.reference()
        );

        addCustomProperties(properties, payload, fields);

        Map<String, Object> saved = saveTransaction(
                institutionId,
                flow,
                transactionId,
                sourceEntityId,
                targetEntityId,
                properties,
                transactionDate
        );
        List<Map<String, Object>> alerts =
                ruleEvaluationService.evaluatePersistedTransaction(
                        institutionId,
                        flowName,
                        transactionId
                );
        Map<String, Object> response = new HashMap<>(saved);
        response.put("alerts", alerts);
        return response;
    }

    private Map<String, Object> saveTransaction(
            String institutionId,
            TransactionFlowConfiguration flow,
            String transactionId,
            String sourceEntityId,
            String targetEntityId,
            Map<String, Object> properties,
            Instant transactionDate
    ) {

        Map<String, Object> parameters = new HashMap<>();

        parameters.put("institutionId", institutionId);
        parameters.put("sourceEntityType", flow.getSourceEntityType());
        parameters.put("sourceEntityId", sourceEntityId);
        parameters.put("targetEntityType", flow.getTargetEntityType());
        parameters.put("targetEntityId", targetEntityId);
        parameters.put("transactionId", transactionId);

        Map<String, Object> neo4jProperties = new HashMap<>(properties);

        Object amountValue = neo4jProperties.get("amount");

        if (amountValue instanceof BigDecimal amount) {
        neo4jProperties.put("amount", amount.doubleValue());
        }

        parameters.put("properties", neo4jProperties);


        parameters.put("transactionDate", transactionDate.toString());

        String cypher = """
                MATCH (source:Entity {
                    institutionId: $institutionId,
                    entityType: $sourceEntityType,
                    entityId: $sourceEntityId
                })

                MATCH (target:Entity {
                    institutionId: $institutionId,
                    entityType: $targetEntityType,
                    entityId: $targetEntityId
                })

                OPTIONAL MATCH (existing:Transaction {
                    institutionId: $institutionId,
                    transactionId: $transactionId
                })

                WITH source, target, existing
                WHERE existing IS NULL

                CREATE (tx:Transaction)

                SET tx += $properties
                SET tx.transactionDate = datetime($transactionDate),
                    tx.createdAt = datetime(),
                    tx.updatedAt = datetime()

                CREATE (tx)-[:FROM_ENTITY]->(source)
                CREATE (tx)-[:TO_ENTITY]->(target)

                RETURN
                    properties(tx) AS transaction,
                    source.entityId AS sourceEntityId,
                    source.entityType AS sourceEntityType,
                    target.entityId AS targetEntityId,
                    target.entityType AS targetEntityType
                """;

        var result = neo4jClient.query(cypher)
                .bindAll(parameters)
                .fetch()
                .one();

        if (result.isPresent()) {
            return new HashMap<>(result.get());
        }

        boolean sourceExists = entityExists(
                institutionId,
                flow.getSourceEntityType(),
                sourceEntityId
        );

        boolean targetExists = entityExists(
                institutionId,
                flow.getTargetEntityType(),
                targetEntityId
        );

        if (!sourceExists) {
            throw new IllegalArgumentException(
                    "Source entity not found: " + sourceEntityId
            );
        }

        if (!targetExists) {
            throw new IllegalArgumentException(
                    "Destination entity not found: " + targetEntityId
            );
        }

        throw new IllegalArgumentException(
                "Transaction already exists: " + transactionId
        );
    }

    private boolean entityExists(
            String institutionId,
            String entityType,
            String entityId
    ) {
        String cypher = """
                MATCH (e:Entity {
                    institutionId: $institutionId,
                    entityType: $entityType,
                    entityId: $entityId
                })
                RETURN count(e) > 0 AS found
                """;

        return neo4jClient.query(cypher)
                .bind(institutionId).to("institutionId")
                .bind(entityType).to("entityType")
                .bind(entityId).to("entityId")
                .fetchAs(Boolean.class)
                .one()
                .orElse(false);
    }

    private void validatePayloadKeys(
            Map<String, Object> payload,
            TransactionFlowRequest.FieldMappings mappings,
            List<TransactionFlowRequest.FieldDefinition> fields
    ) {
        Set<String> allowed = new HashSet<>();

        allowed.add(mappings.transactionId());
        allowed.add(mappings.sourceEntityId());
        allowed.add(mappings.targetEntityId());
        allowed.add(mappings.amount());
        allowed.add(mappings.currency());
        allowed.add(mappings.transactionDate());

        addMapping(allowed, mappings.status());
        addMapping(allowed, mappings.channel());
        addMapping(allowed, mappings.reference());

        Set<String> customNames = new HashSet<>();

        for (var field : fields) {
            validateSafeName(field.name());

            if (RESERVED_PROPERTIES.contains(field.name())) {
                throw new IllegalArgumentException(
                        "Transaction field uses a reserved name: "
                                + field.name()
                );
            }

            if (!customNames.add(field.name())) {
                throw new IllegalArgumentException(
                        "Duplicate transaction field: " + field.name()
                );
            }

            if (allowed.contains(field.name())) {
                throw new IllegalArgumentException(
                        "A custom field cannot reuse a mapped field name: "
                                + field.name()
                );
            }

            allowed.add(field.name());
        }

        for (String key : payload.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException(
                        "Unconfigured transaction field: " + key
                );
            }
        }

        for (var field : fields) {
            Object value = payload.get(field.name());

            if (field.required() && isMissing(value)) {
                throw new IllegalArgumentException(
                        "Required transaction field is missing: "
                                + field.name()
                );
            }

            if (!isMissing(value)) {
                validateFieldType(field, value);
            }
        }
    }

    private void validateFieldType(
            TransactionFlowRequest.FieldDefinition field,
            Object value
    ) {
        boolean valid = switch (field.type().toUpperCase()) {
            case "STRING" -> value instanceof String;
            case "NUMBER" -> value instanceof Number;
            case "BOOLEAN" -> value instanceof Boolean;
            case "DATE" -> value instanceof String
                    && parseDate((String) value) != null;
            default -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid value for transaction field: " + field.name()
                            + ". Expected type: " + field.type()
            );
        }
    }

    private void addCustomProperties(
            Map<String, Object> properties,
            Map<String, Object> payload,
            List<TransactionFlowRequest.FieldDefinition> fields
    ) {
        for (var field : fields) {
            Object value = payload.get(field.name());

            if (value != null) {
                properties.put(field.name(), value);
            }
        }
    }

    private void addOptionalProperty(
            Map<String, Object> properties,
            String propertyName,
            Map<String, Object> payload,
            String mappedField
    ) {
        if (mappedField == null) {
            return;
        }

        Object value = payload.get(mappedField);

        if (value != null) {
            if (!(value instanceof String stringValue)
                    || stringValue.isBlank()) {
                throw new IllegalArgumentException(
                        "Invalid value for " + mappedField
                );
            }

            properties.put(propertyName, stringValue);
        }
    }

    private String requiredString(
            Map<String, Object> payload,
            String fieldName
    ) {
        Object value = payload.get(fieldName);

        if (!(value instanceof String stringValue)
                || stringValue.isBlank()) {
            throw new IllegalArgumentException(
                    "Missing or invalid transaction field: " + fieldName
            );
        }

        return stringValue.trim();
    }

    private BigDecimal requiredAmount(
            Map<String, Object> payload,
            String fieldName
    ) {
        Object value = payload.get(fieldName);

        if (!(value instanceof Number)) {
            throw new IllegalArgumentException(
                    "Missing or invalid transaction amount: " + fieldName
            );
        }

        BigDecimal amount = new BigDecimal(value.toString());

        if (amount.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Transaction amount must be greater than zero."
            );
        }

        return amount;
    }

    private Instant requiredDate(
            Map<String, Object> payload,
            String fieldName
    ) {
        Object value = payload.get(fieldName);

        if (!(value instanceof String dateValue)) {
            throw new IllegalArgumentException(
                    "Missing or invalid transaction date: " + fieldName
            );
        }

        Instant parsed = parseDate(dateValue);

        if (parsed == null) {
            throw new IllegalArgumentException(
                    "Transaction date must be an ISO-8601 date-time."
            );
        }

        return parsed;
    }

    private Instant parseDate(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (DateTimeParseException exception) {
                return null;
            }
        }
    }

    private boolean isMissing(Object value) {
        return value == null
                || (value instanceof String stringValue
                && stringValue.isBlank());
    }

    private void addMapping(Set<String> allowed, String mapping) {
        if (mapping != null && !mapping.isBlank()) {
            allowed.add(mapping);
        }
    }

    private void validateSafeName(String value) {
        if (value == null || !SAFE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Invalid transaction field name: " + value
            );
        }
    }

    private TransactionFlowRequest.FieldMappings readMappings(String json) {
        try {
            return objectMapper.readValue(
                    json,
                    TransactionFlowRequest.FieldMappings.class
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not read transaction flow mappings.",
                    exception
            );
        }
    }

    private List<TransactionFlowRequest.FieldDefinition> readFields(
            String json
    ) {
        try {
            return objectMapper.readValue(
                    json,
                    new TypeReference<List<TransactionFlowRequest.FieldDefinition>>() {}
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Could not read transaction flow fields.",
                    exception
            );
        }
    }



///////////////////---------------------------/////////////////////////////////


 public List<Map<String, Object>> getEntityTransactions(
            String institutionId,
            String entityType,
            String entityId,
            String direction,
            String fromDate,
            String toDate,
            Double minAmount,
            Double maxAmount,
            String currency,
            String status,
            int limit
    ) {
        validateDirection(direction);
        validateDates(fromDate, toDate);
        validateAmountRange(minAmount, maxAmount);

        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException(
                    "Limit must be between 1 and 500."
            );
        }

        Map<String, Object> parameters = new HashMap<>();

        parameters.put("institutionId", institutionId);
        parameters.put("entityType", entityType);
        parameters.put("entityId", entityId);
        parameters.put("direction", direction.toUpperCase(Locale.ROOT));

        parameters.put("fromDate", fromDate == null ? "" : fromDate);
        parameters.put("toDate", toDate == null ? "" : toDate);

        parameters.put("minAmount", minAmount == null ? -1.0 : minAmount);
        parameters.put("maxAmount", maxAmount == null ? -1.0 : maxAmount);

        parameters.put("currency", currency == null ? "" : currency);
        parameters.put("status", status == null ? "" : status);
        parameters.put("limit", limit);

        String cypher = """
                MATCH (selected:Entity {
                    institutionId: $institutionId,
                    entityType: $entityType,
                    entityId: $entityId
                })

                MATCH (tx:Transaction {
                    institutionId: $institutionId
                })-[:FROM_ENTITY]->(source:Entity)

                MATCH (tx)-[:TO_ENTITY]->(target:Entity)

                WHERE
                    (
                        ($direction = 'BOTH'
                            AND (source = selected OR target = selected))
                        OR
                        ($direction = 'OUTGOING'
                            AND source = selected)
                        OR
                        ($direction = 'INCOMING'
                            AND target = selected)
                    )

                    AND (
                        $fromDate = ''
                        OR tx.transactionDate >= datetime($fromDate)
                    )

                    AND (
                        $toDate = ''
                        OR tx.transactionDate <= datetime($toDate)
                    )

                    AND (
                        $minAmount < 0
                        OR tx.amount >= $minAmount
                    )

                    AND (
                        $maxAmount < 0
                        OR tx.amount <= $maxAmount
                    )

                    AND (
                        $currency = ''
                        OR tx.currency = $currency
                    )

                    AND (
                        $status = ''
                        OR tx.status = $status
                    )

                RETURN
                    properties(tx) AS transaction,
                    properties(source) AS source,
                    properties(target) AS target,
                    CASE
                        WHEN source = selected THEN 'OUTGOING'
                        ELSE 'INCOMING'
                    END AS direction

                ORDER BY tx.transactionDate DESC

                LIMIT $limit
                """;

        return neo4jClient.query(cypher)
                .bindAll(parameters)
                .fetch()
                .all()
                .stream()
                .toList();
    }

    private void validateDirection(String direction) {
        if (direction == null) {
            throw new IllegalArgumentException(
                    "Direction is required."
            );
        }

        String normalized = direction.toUpperCase(Locale.ROOT);

        if (!List.of("BOTH", "INCOMING", "OUTGOING")
                .contains(normalized)) {
            throw new IllegalArgumentException(
                    "Direction must be BOTH, INCOMING or OUTGOING."
            );
        }
    }

    private void validateDates(String fromDate, String toDate) {

        Instant from = parseDate(fromDate, "fromDate");
        Instant to = parseDate(toDate, "toDate");

        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException(
                    "fromDate cannot be later than toDate."
            );
        }
    }

    private Instant parseDate(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return Instant.parse(value);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(
                    fieldName + " must be a valid ISO-8601 timestamp."
            );
        }
    }

    private void validateAmountRange(
            Double minAmount,
            Double maxAmount
    ) {
        if (minAmount != null && minAmount < 0) {
            throw new IllegalArgumentException(
                    "Minimum amount cannot be negative."
            );
        }

        if (maxAmount != null && maxAmount < 0) {
            throw new IllegalArgumentException(
                    "Maximum amount cannot be negative."
            );
        }

        if (minAmount != null
                && maxAmount != null
                && minAmount > maxAmount) {
            throw new IllegalArgumentException(
                    "Minimum amount cannot exceed maximum amount."
            );
        }
    }


}
