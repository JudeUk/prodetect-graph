package com.prodetect.backend.rules;

import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AlertService {

    private static final List<String> STATUSES =
            List.of("NEW", "UNDER_REVIEW", "RESOLVED", "ESCALATED");
    private static final List<String> SEVERITIES =
            List.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private final Neo4jClient neo4jClient;
    private final ObjectMapper objectMapper;

    public AlertService(Neo4jClient neo4jClient, ObjectMapper objectMapper) {
        this.neo4jClient = neo4jClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Map<String, Object> createIfAbsent(
            TransactionRule rule,
            String transactionId,
            String flowName,
            String reason,
            List<Map<String, Object>> evidence
    ) {
        String now = Instant.now().toString();
        String alertId = UUID.randomUUID().toString();
        String deduplicationKey = rule.getId() + ":" + transactionId;
        String evidenceJson = objectMapper.writeValueAsString(evidence);

        String cypher = """
                MERGE (alert:TransactionAlert {
                    institutionId: $institutionId,
                    deduplicationKey: $deduplicationKey
                })
                ON CREATE SET
                    alert.id = $alertId,
                    alert.ruleId = $ruleId,
                    alert.ruleName = $ruleName,
                    alert.transactionId = $transactionId,
                    alert.flowName = $flowName,
                    alert.severity = $severity,
                    alert.matchReason = $matchReason,
                    alert.evidenceJson = $evidenceJson,
                    alert.status = 'NEW',
                    alert.createdAt = datetime($now),
                    alert.updatedAt = datetime($now)
                RETURN properties(alert) AS alert
                """;

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("institutionId", rule.getInstitutionId());
        parameters.put("deduplicationKey", deduplicationKey);
        parameters.put("alertId", alertId);
        parameters.put("ruleId", rule.getId());
        parameters.put("ruleName", rule.getName());
        parameters.put("transactionId", transactionId);
        parameters.put("flowName", flowName);
        parameters.put("severity", rule.getSeverity());
        parameters.put("matchReason", reason);
        parameters.put("evidenceJson", evidenceJson);
        parameters.put("now", now);

        Map<String, Object> raw = neo4jClient.query(cypher)
                .bindAll(parameters)
                .fetch()
                .one()
                .map(result -> mapValue(result.get("alert")))
                .orElseThrow(() -> new IllegalStateException(
                        "Could not persist transaction alert."
                ));
        return presentAlert(raw);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(
            String institutionId,
            String status,
            String severity,
            String ruleId,
            String transactionId,
            String fromDate,
            String toDate,
            int limit,
            int offset
    ) {
        validateFilters(status, severity, fromDate, toDate, limit, offset);
        String cypher = """
                MATCH (alert:TransactionAlert {institutionId: $institutionId})
                WHERE ($status = '' OR alert.status = $status)
                    AND ($severity = '' OR alert.severity = $severity)
                    AND ($ruleId = '' OR alert.ruleId = $ruleId)
                    AND ($transactionId = '' OR alert.transactionId = $transactionId)
                    AND ($fromDate = '' OR alert.createdAt >= datetime($fromDate))
                    AND ($toDate = '' OR alert.createdAt <= datetime($toDate))
                RETURN properties(alert) AS alert
                ORDER BY alert.createdAt DESC
                SKIP $offset
                LIMIT $limit
                """;
        return neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "status", normalizedFilter(status),
                        "severity", normalizedFilter(severity),
                        "ruleId", valueOrEmpty(ruleId),
                        "transactionId", valueOrEmpty(transactionId),
                        "fromDate", valueOrEmpty(fromDate),
                        "toDate", valueOrEmpty(toDate),
                        "limit", limit,
                        "offset", offset
                ))
                .fetch()
                .all()
                .stream()
                .map(row -> presentAlert(mapValue(row.get("alert"))))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(String institutionId, String alertId) {
        return findAlert(institutionId, alertId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> investigationContext(
            String institutionId,
            String alertId
    ) {
        Map<String, Object> alert = findAlert(institutionId, alertId);
        String cypher = """
                MATCH (tx:Transaction {
                    institutionId: $institutionId,
                    transactionId: $transactionId
                })
                OPTIONAL MATCH (tx)-[:FROM_ENTITY]->(source:Entity)
                OPTIONAL MATCH (tx)-[:TO_ENTITY]->(target:Entity)
                OPTIONAL MATCH (tx)-[participation:PARTICIPATES_AS]->(participant:Entity)
                RETURN properties(tx) AS transaction,
                       properties(source) AS sourceEntity,
                       properties(target) AS targetEntity,
                       collect({
                           role: participation.role,
                           entity: properties(participant)
                       }) AS participatingEntities
                """;
        Map<String, Object> context = neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "transactionId", alert.get("transactionId")
                ))
                .fetch()
                .one()
                .map(row -> {
                    Map<String, Object> result = new HashMap<>();
                    result.put("transaction", row.get("transaction"));
                    result.put("sourceEntity", row.get("sourceEntity"));
                    result.put("targetEntity", row.get("targetEntity"));
                    result.put(
                            "participatingEntities",
                            participantEntities(row.get("participatingEntities"))
                    );
                    return result;
                })
                .orElseThrow(() -> new IllegalArgumentException(
                        "Transaction for alert was not found."
                ));
        List<Map<String, Object>> entityReferences = evidenceEntityReferences(alert);
        List<Map<String, Object>> relatedEntities = entityReferences.isEmpty()
                ? List.of()
                : neo4jClient.query("""
                        UNWIND $entities AS entityReference
                        MATCH (entity:Entity {
                            institutionId: $institutionId,
                            entityType: entityReference.entityType,
                            entityId: entityReference.entityId
                        })
                        RETURN collect(properties(entity)) AS entities
                        """)
                        .bindAll(Map.of(
                                "institutionId", institutionId,
                                "entities", entityReferences
                        ))
                        .fetch()
                        .one()
                        .map(row -> mapList(row.get("entities")))
                        .orElse(List.of());
        context.put("alert", alert);
        context.put("relatedEntities", relatedEntities);
        context.put("entityGraphUrl", graphUrl(context));
        context.put("transactionFlowUrl", flowUrl(context));
        return context;
    }

    @Transactional
    public Map<String, Object> updateStatus(
            String institutionId,
            String alertId,
            String status
    ) {
        String normalized = normalizedFilter(status);
        if (!STATUSES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Alert status must be NEW, UNDER_REVIEW, RESOLVED, or ESCALATED."
            );
        }
        String cypher = """
                MATCH (alert:TransactionAlert {
                    institutionId: $institutionId,
                    id: $alertId
                })
                SET alert.status = $status,
                    alert.updatedAt = datetime()
                RETURN properties(alert) AS alert
                """;
        return neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "alertId", alertId,
                        "status", normalized
                ))
                .fetch()
                .one()
                .map(row -> presentAlert(mapValue(row.get("alert"))))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Alert not found: " + alertId
                ));
    }

    private Map<String, Object> findAlert(String institutionId, String alertId) {
        String cypher = """
                MATCH (alert:TransactionAlert {
                    institutionId: $institutionId,
                    id: $alertId
                })
                RETURN properties(alert) AS alert
                """;
        return neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "alertId", alertId
                ))
                .fetch()
                .one()
                .map(row -> presentAlert(mapValue(row.get("alert"))))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Alert not found: " + alertId
                ));
    }

    private void validateFilters(
            String status,
            String severity,
            String fromDate,
            String toDate,
            int limit,
            int offset
    ) {
        if (status != null && !status.isBlank()
                && !STATUSES.contains(normalizedFilter(status))) {
            throw new IllegalArgumentException("Invalid alert status filter.");
        }
        if (severity != null && !severity.isBlank()
                && !SEVERITIES.contains(normalizedFilter(severity))) {
            throw new IllegalArgumentException("Invalid alert severity filter.");
        }
        if (limit < 1 || limit > 500 || offset < 0) {
            throw new IllegalArgumentException(
                    "Alert limit must be 1..500 and offset must be non-negative."
            );
        }
        Instant from = parseDate(fromDate, "fromDate");
        Instant to = parseDate(toDate, "toDate");
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException(
                    "fromDate must not be after toDate."
            );
        }
    }

    private Instant parseDate(String value, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (Exception e) {
            throw new IllegalArgumentException(
                    name + " must be an ISO-8601 instant."
            );
        }
    }

    private Map<String, Object> presentAlert(Map<String, Object> raw) {
        Map<String, Object> alert = new HashMap<>(raw);
        Object evidenceJson = alert.remove("evidenceJson");
        if (evidenceJson instanceof String json) {
            try {
                alert.put("evidence", objectMapper.readValue(
                        json,
                        new TypeReference<List<Map<String, Object>>>() {}
                ));
            } catch (Exception e) {
                throw new IllegalStateException("Could not read alert evidence.", e);
            }
        }
        return alert;
    }

    private Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new HashMap<>();
            map.forEach((key, entry) -> result.put(String.valueOf(key), entry));
            return result;
        }
        throw new IllegalStateException("Unexpected alert result.");
    }

    private List<Map<String, Object>> evidenceEntityReferences(
            Map<String, Object> alert
    ) {
        if (!(alert.get("evidence") instanceof List<?> evidence)) {
            return List.of();
        }
        Map<String, Map<String, Object>> unique = new HashMap<>();
        for (Object item : evidence) {
            if (!(item instanceof Map<?, ?> entry)
                    || entry.get("entityType") == null
                    || entry.get("entityId") == null) {
                continue;
            }
            String type = entry.get("entityType").toString();
            String id = entry.get("entityId").toString();
            unique.put(type + ":" + id, Map.of(
                    "entityType", type,
                    "entityId", id
            ));
        }
        return new ArrayList<>(unique.values());
    }

    private List<Map<String, Object>> mapList(Object value) {
        if (!(value instanceof List<?> values)) {
            throw new IllegalStateException("Unexpected related entity result.");
        }
        return values.stream()
                .filter(Map.class::isInstance)
                .map(item -> mapValue(item))
                .toList();
    }

    private List<Map<String, Object>> participantEntities(Object value) {
        if (!(value instanceof List<?> items)) {
            return List.of();
        }
        List<Map<String, Object>> participants = new ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> entry)
                    || entry.get("role") == null
                    || !(entry.get("entity") instanceof Map<?, ?> entity)) {
                continue;
            }
            Map<String, Object> properties = mapValue(entity);
            properties.put("role", entry.get("role"));
            participants.add(properties);
        }
        return participants;
    }

    private String graphUrl(Map<String, Object> context) {
        Map<String, Object> entity = mapValue(context.get("sourceEntity"));
        return "/api/graph/" + entity.get("institutionId") + "/"
                + entity.get("entityType") + "/" + entity.get("entityId");
    }

    private String flowUrl(Map<String, Object> context) {
        Map<String, Object> entity = mapValue(context.get("sourceEntity"));
        return "/api/transactions/flow/" + entity.get("institutionId") + "/"
                + entity.get("entityType") + "/" + entity.get("entityId");
    }

    private String normalizedFilter(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    private String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }
}
