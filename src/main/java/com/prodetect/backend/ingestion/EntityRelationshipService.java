
package com.prodetect.backend.ingestion;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.SchemaRequest;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

@Service
public class EntityRelationshipService {

    private final EntitySchemaRepository schemaRepository;
    private final Neo4jClient neo4jClient;
    private final ObjectMapper objectMapper;

    public EntityRelationshipService(
            EntitySchemaRepository schemaRepository,
            Neo4jClient neo4jClient,
            ObjectMapper objectMapper
    ) {
        this.schemaRepository = schemaRepository;
        this.neo4jClient = neo4jClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Map<String, Object> createRelationship(
            String institutionId,
            String sourceEntity,
            String relationshipName,
            RelationshipRequest request
    ) {
        EntitySchema schema = schemaRepository
                .findByInstitutionIdAndName(institutionId, sourceEntity)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Source entity schema not found: " + sourceEntity
                ));

        List<SchemaRequest.RelationshipDefinition> relationships;

        try {
            relationships = objectMapper.readValue(
                    schema.getRelationshipsJson(),
                    new TypeReference<List<SchemaRequest.RelationshipDefinition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException("Could not read relationship schema", e);
        }

        SchemaRequest.RelationshipDefinition definition = relationships.stream()
                .filter(r -> r.name().equals(relationshipName))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Relationship not configured: " + relationshipName
                ));

        String targetEntity = definition.targetEntity();
        String sourceField = definition.sourceField();
        String targetField = definition.targetField();

        String cypher = """
                MATCH (source:Entity {
                    institutionId: $institutionId,
                    entityType: $sourceEntity
                })
                WHERE source[$sourceField] = $sourceValue

                MATCH (target:Entity {
                    institutionId: $institutionId,
                    entityType: $targetEntity
                })
                WHERE target[$targetField] = $targetValue

                MERGE (source)-[r:RELATED_TO {
                    institutionId: $institutionId,
                    relationshipType: $relationshipName
                }]->(target)

                ON CREATE SET r.createdAt = datetime()
                SET r.updatedAt = datetime()

                RETURN
                    source.entityId AS sourceId,
                    source.entityType AS sourceEntity,
                    target.entityId AS targetId,
                    target.entityType AS targetEntity,
                    r.relationshipType AS relationshipType
                """;

        Map<String, Object> result = neo4jClient.query(cypher)
                .bind(institutionId).to("institutionId")
                .bind(sourceEntity).to("sourceEntity")
                .bind(targetEntity).to("targetEntity")
                .bind(sourceField).to("sourceField")
                .bind(targetField).to("targetField")
                .bind(request.sourceValue()).to("sourceValue")
                .bind(request.targetValue()).to("targetValue")
                .bind(relationshipName).to("relationshipName")
                .fetch()
                .one()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Could not create relationship. Check that both entities exist and their identifiers are correct."
                ));

        return Map.of(
                "message", "Relationship created successfully",
                "relationship", result
        );
    }
}
