
package com.prodetect.backend.transaction;

import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;

import java.util.*;

@Service
public class TransactionFlowInvestigationService {

    private final Neo4jClient neo4jClient;

    public TransactionFlowInvestigationService(Neo4jClient neo4jClient) {
        this.neo4jClient = neo4jClient;
    }

    public Map<String, Object> trace(
            String institutionId,
            String entityType,
            String entityId,
            String direction,
            int maxDepth,
            int limit
    ) {

        validate(direction, maxDepth, limit);

        direction = direction.toUpperCase(Locale.ROOT);

        Map<String, Object> root = findEntity(
                institutionId,
                entityType,
                entityId
        );

        if (root == null) {
            throw new IllegalArgumentException(
                    "Investigation starting entity was not found."
            );
        }

        Map<String, Map<String, Object>> entities =
                new LinkedHashMap<>();

        Map<String, Map<String, Object>> transactions =
                new LinkedHashMap<>();

        Map<String, Map<String, Object>> flows =
                new LinkedHashMap<>();

        Set<String> visitedEntities = new HashSet<>();

        List<Map<String, Object>> frontier = new ArrayList<>();

        String rootKey = entityKey(entityType, entityId);

        entities.put(rootKey, root);
        visitedEntities.add(rootKey);

        frontier.add(entityReference(entityType, entityId));

        for (int depth = 1;
             depth <= maxDepth && !frontier.isEmpty();
             depth++) {

            int remaining = limit - transactions.size();

            if (remaining <= 0) {
                break;
            }

            List<Map<String, Object>> discovered =
                    findTransactions(
                            institutionId,
                            frontier,
                            direction,
                            remaining
                    );

            List<Map<String, Object>> nextFrontier =
                    new ArrayList<>();

            for (Map<String, Object> result : discovered) {

                Map<String, Object> transaction =
                        mapValue(result.get("transaction"));

                Map<String, Object> source =
                        mapValue(result.get("source"));

                Map<String, Object> target =
                        mapValue(result.get("target"));
                List<Map<String, Object>> participatingEntities =
                        participantEntities(result.get("participatingEntities"));

                String transactionId =
                        String.valueOf(transaction.get("transactionId"));

                String sourceType =
                        String.valueOf(source.get("entityType"));

                String sourceId =
                        String.valueOf(source.get("entityId"));

                String targetType =
                        String.valueOf(target.get("entityType"));

                String targetId =
                        String.valueOf(target.get("entityId"));

                String sourceKey = entityKey(sourceType, sourceId);
                String targetKey = entityKey(targetType, targetId);

                entities.putIfAbsent(sourceKey, source);
                entities.putIfAbsent(targetKey, target);

                transactions.putIfAbsent(transactionId, transaction);

                Map<String, Object> flow = new LinkedHashMap<>();

                flow.put("transactionId", transactionId);
                flow.put("sourceEntityType", sourceType);
                flow.put("sourceEntityId", sourceId);
                flow.put("targetEntityType", targetType);
                flow.put("targetEntityId", targetId);
                flow.put("amount", transaction.get("amount"));
                flow.put("currency", transaction.get("currency"));
                flow.put("transactionDate",
                        transaction.get("transactionDate"));
                flow.put("participatingEntities", participatingEntities);

                flows.putIfAbsent(transactionId, flow);

                if (direction.equals("OUTGOING")
                        || direction.equals("BOTH")) {

                    addToFrontier(
                            targetType,
                            targetId,
                            visitedEntities,
                            nextFrontier
                    );
                }

                if (direction.equals("INCOMING")
                        || direction.equals("BOTH")) {

                    addToFrontier(
                            sourceType,
                            sourceId,
                            visitedEntities,
                            nextFrontier
                    );
                }
            }

            frontier = nextFrontier;
        }

        Map<String, Object> response = new LinkedHashMap<>();

        response.put("root", root);
        response.put("direction", direction);
        response.put("maxDepth", maxDepth);
        response.put("entities", new ArrayList<>(entities.values()));
        response.put("transactions",
                new ArrayList<>(transactions.values()));
        response.put("flows", new ArrayList<>(flows.values()));

        response.put("summary", Map.of(
                "entityCount", entities.size(),
                "transactionCount", transactions.size(),
                "flowCount", flows.size()
        ));

        return response;
    }

    private Map<String, Object> findEntity(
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
                RETURN properties(e) AS entity
                """;

        return neo4jClient.query(cypher)
                .bind(institutionId).to("institutionId")
                .bind(entityType).to("entityType")
                .bind(entityId).to("entityId")
                .fetch()
                .one()
                .map(result -> mapValue(result.get("entity")))
                .orElse(null);
    }

    private List<Map<String, Object>> findTransactions(
            String institutionId,
            List<Map<String, Object>> frontier,
            String direction,
            int limit
    ) {

        String cypher = """
                UNWIND $frontier AS item

                MATCH (selected:Entity {
                    institutionId: $institutionId,
                    entityType: item.entityType,
                    entityId: item.entityId
                })

                MATCH (tx:Transaction {
                    institutionId: $institutionId
                })-[:FROM_ENTITY]->(source:Entity)

                MATCH (tx)-[:TO_ENTITY]->(target:Entity)
                OPTIONAL MATCH (tx)-[participation:PARTICIPATES_AS]->(participant:Entity)

                WHERE
                    (
                        $direction = 'BOTH'
                        AND (source = selected OR target = selected)
                    )
                    OR
                    (
                        $direction = 'OUTGOING'
                        AND source = selected
                    )
                    OR
                    (
                        $direction = 'INCOMING'
                        AND target = selected
                    )

                RETURN DISTINCT
                    properties(tx) AS transaction,
                    properties(source) AS source,
                    properties(target) AS target,
                    collect({
                        role: participation.role,
                        entity: properties(participant)
                    }) AS participatingEntities

                ORDER BY transaction.transactionDate ASC

                LIMIT $limit
                """;

        return neo4jClient.query(cypher)
                .bind(institutionId).to("institutionId")
                .bind(frontier).to("frontier")
                .bind(direction).to("direction")
                .bind(limit).to("limit")
                .fetch()
                .all()
                .stream()
                .toList();
    }

    private void addToFrontier(
            String entityType,
            String entityId,
            Set<String> visited,
            List<Map<String, Object>> frontier
    ) {

        String key = entityKey(entityType, entityId);

        if (visited.add(key)) {
            frontier.add(entityReference(entityType, entityId));
        }
    }

    private Map<String, Object> entityReference(
            String entityType,
            String entityId
    ) {
        Map<String, Object> reference = new HashMap<>();

        reference.put("entityType", entityType);
        reference.put("entityId", entityId);

        return reference;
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

    private String entityKey(String entityType, String entityId) {
        return entityType + "::" + entityId;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }

        throw new IllegalStateException(
                "Unexpected Neo4j result structure."
        );
    }

    private void validate(
            String direction,
            int maxDepth,
            int limit
    ) {

        if (direction == null || !List.of(
                "BOTH", "INCOMING", "OUTGOING"
        ).contains(direction.toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException(
                    "Direction must be BOTH, INCOMING or OUTGOING."
            );
        }

        if (maxDepth < 1 || maxDepth > 5) {
            throw new IllegalArgumentException(
                    "Investigation depth must be between 1 and 5."
            );
        }

        if (limit < 1 || limit > 1000) {
            throw new IllegalArgumentException(
                    "Transaction limit must be between 1 and 1000."
            );
        }
    }
}
