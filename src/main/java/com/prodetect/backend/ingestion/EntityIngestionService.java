package com.prodetect.backend.ingestion;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.RelationshipDefinitionValidator;
import com.prodetect.backend.schema.SchemaRequest;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class EntityIngestionService {

    private final EntitySchemaRepository schemaRepository;
    private final RelationshipDefinitionValidator relationshipValidator;
    private final Neo4jClient neo4jClient;
    private final ObjectMapper objectMapper;

    private static final Pattern SAFE_NAME =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    private static final Set<String> RESERVED_FIELDS = Set.of(
            "institutionId",
            "entityType",
            "entityId",
            "createdAt",
            "updatedAt"
    );

    public EntityIngestionService(
            EntitySchemaRepository schemaRepository,
            RelationshipDefinitionValidator relationshipValidator,
            Neo4jClient neo4jClient,
            ObjectMapper objectMapper
    ) {
        this.schemaRepository = schemaRepository;
        this.relationshipValidator = relationshipValidator;
        this.neo4jClient = neo4jClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Map<String, Object> ingest(
            String institutionId,
            String entityType,
            Map<String, Object> payload
    ) {
        // 1. Validate entity type
        if (!SAFE_NAME.matcher(entityType).matches()) {
            throw new IllegalArgumentException("Invalid entity type.");
        }

        EntitySchema schema = schemaRepository
                .findByInstitutionIdAndName(institutionId, entityType)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No schema found for entity: " + entityType
                ));

        // 3. Read configured fields
        List<SchemaRequest.FieldDefinition> fields;

        try {
            fields = objectMapper.readValue(
                    schema.getFieldsJson(),
                    new TypeReference<List<SchemaRequest.FieldDefinition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException("Could not read entity schema.", e);
        }

        // 4. Find the unique identifier field
        List<SchemaRequest.FieldDefinition> identifiers =
                fields.stream()
                        .filter(SchemaRequest.FieldDefinition::unique)
                        .toList();

        if (identifiers.size() != 1) {
            throw new IllegalStateException(
                    "Entity schema must have exactly one unique identifier field."
            );
        }
        
        // 5. Validate payload and prepare Neo4j properties
        Map<String, Object> properties = validatePayload(fields, payload, true);

        SchemaRequest.FieldDefinition identifier = identifiers.get(0);

        Object identifierValue = properties.get(identifier.name());

        if (identifierValue == null || identifierValue.toString().isBlank()) {
            throw new IllegalArgumentException(
                    "Unique identifier cannot be empty: " + identifier.name()
            );
        }

        String entityId = identifierValue.toString();
        List<ResolvedRelationship> relationships =
                resolveRelationships(
                        institutionId,
                        entityType,
                        fields,
                        properties,
                        schema,
                        null
                );

        // 6. Add platform-managed properties
        properties.put("institutionId", institutionId);
        properties.put("entityType", entityType);
        properties.put("entityId", entityId);

        saveEntity(institutionId, entityType, entityId, properties);

        for (ResolvedRelationship relationship : relationships) {
            updateConfiguredRelationship(
                    institutionId,
                    entityType,
                    entityId,
                    relationship
            );
        }

        return Map.of(
                "message", "Entity ingested successfully",
                "institutionId", institutionId,
                "entity", Map.of(
                        "entityId", entityId,
                        "entityType", entityType
                )
        );
    }

    @Transactional
    public Map<String, Object> upsertEntity(
            String institutionId,
            String entityType,
            String entityId,
            Map<String, Object> payload
    ) {
        if (!SAFE_NAME.matcher(entityType).matches()) {
            throw new IllegalArgumentException("Invalid entity type.");
        }
        if (entityId == null || entityId.isBlank()) {
            throw new IllegalArgumentException("Entity ID cannot be empty.");
        }

        EntitySchema schema = schemaRepository
                .findByInstitutionIdAndName(institutionId, entityType)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No schema found for entity: " + entityType
                ));
        List<SchemaRequest.FieldDefinition> fields = readFields(schema);
        Map<String, Object> properties =
                validatePayload(fields, payload, false);

        return saveEntity(institutionId, entityType, entityId, properties);
    }

    @Transactional
    public void establishConfiguredRelationships(
            String institutionId,
            String entityType,
            String entityId,
            Map<String, Object> payload,
            List<String> relationshipNames
    ) {
        EntitySchema schema = schemaRepository
                .findByInstitutionIdAndName(institutionId, entityType)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No schema found for entity: " + entityType
                ));
        List<SchemaRequest.FieldDefinition> fields = readFields(schema);
        List<ResolvedRelationship> relationships = resolveRelationships(
                institutionId,
                entityType,
                fields,
                payload,
                schema,
                relationshipNames
        );
        for (ResolvedRelationship relationship : relationships) {
            updateConfiguredRelationship(
                    institutionId,
                    entityType,
                    entityId,
                    relationship
            );
        }
    }

    private Map<String, Object> saveEntity(
            String institutionId,
            String entityType,
            String entityId,
            Map<String, Object> properties
    ) {
        Map<String, Object> managedProperties = new HashMap<>(properties);
        managedProperties.put("institutionId", institutionId);
        managedProperties.put("entityType", entityType);
        managedProperties.put("entityId", entityId);

        String cypher = """
                MERGE (n:Entity {
                    institutionId: $institutionId,
                    entityType: $entityType,
                    entityId: $entityId
                })
                ON CREATE SET n.createdAt = datetime()
                SET n += $properties,
                    n.updatedAt = datetime()
                RETURN n.entityId AS entityId,
                       n.entityType AS entityType,
                       toString(n.createdAt) AS createdAt,
                       toString(n.updatedAt) AS updatedAt
                """;

        Map<String, Object> result = neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "entityType", entityType,
                        "entityId", entityId,
                        "properties", managedProperties
                ))
                .fetch()
                .one()
                .orElseThrow(() ->
                        new IllegalStateException("Could not save entity."));

        return result;
    }

    private List<ResolvedRelationship> resolveRelationships(
            String institutionId,
            String sourceEntity,
            List<SchemaRequest.FieldDefinition> sourceFields,
            Map<String, Object> properties,
            EntitySchema sourceSchema,
            List<String> relationshipNames
    ) {
        List<SchemaRequest.RelationshipDefinition> definitions;

        try {
            String relationshipsJson = sourceSchema.getRelationshipsJson();
            definitions = relationshipsJson == null
                    ? List.of()
                    : objectMapper.readValue(
                            relationshipsJson,
                            new TypeReference<List<SchemaRequest.RelationshipDefinition>>() {}
                    );
            definitions = definitions.stream()
                    .map(definition -> definition.sourceEntity() == null
                            ? new SchemaRequest.RelationshipDefinition(
                                    sourceEntity,
                                    definition.name(),
                                    definition.targetEntity(),
                                    definition.sourceField(),
                                    definition.targetField()
                            )
                            : definition)
                    .toList();
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not read relationship definitions.",
                    e
            );
        }

        Set<String> selected = relationshipNames == null
                ? null
                : new HashSet<>(relationshipNames);
        List<ResolvedRelationship> resolved = new ArrayList<>();
        for (SchemaRequest.RelationshipDefinition definition : definitions) {
            if (selected != null && !selected.contains(definition.name())) {
                continue;
            }
            relationshipValidator.validate(
                    institutionId,
                    sourceEntity,
                    sourceFields,
                    definition
            );
            SchemaRequest.FieldDefinition sourceField = sourceFields.stream()
                    .filter(field -> field.name().equals(definition.sourceField()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException(
                            "Relationship source field is not defined: "
                                    + definition.sourceField()
                    ));

            Object value = properties.get(definition.sourceField());
            boolean missingValue =
                    value == null || value instanceof String text && text.isBlank();
            if (missingValue && sourceField.required()) {
                throw new IllegalArgumentException(
                        "Required relationship field missing: "
                                + definition.sourceField()
                );
            }

            String targetEntityId = missingValue
                    ? null
                    : resolveTargetEntityId(institutionId, definition, value);
            resolved.add(new ResolvedRelationship(
                    definition.name(),
                    definition.targetEntity(),
                    EntityRelationshipService.definitionId(
                            definition.sourceEntity(),
                            definition.name()
                    ),
                    targetEntityId
            ));
        }

        return resolved;
    }

    private String resolveTargetEntityId(
            String institutionId,
            SchemaRequest.RelationshipDefinition relationship,
            Object value
    ) {
        String cypher = """
                MATCH (target:Entity {
                    institutionId: $institutionId,
                    entityType: $targetEntity
                })
                WHERE target[$targetField] = $targetValue
                RETURN target.entityId AS targetId
                """;

        List<Map<String, Object>> targets = neo4jClient.query(cypher)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "targetEntity", relationship.targetEntity(),
                        "targetField", relationship.targetField(),
                        "targetValue", value
                ))
                .fetch()
                .all()
                .stream()
                .toList();

        if (targets.size() != 1 || targets.get(0).get("targetId") == null) {
            throw new IllegalArgumentException(
                    "Relationship target not found or is not unique: "
                            + relationship.targetEntity() + "."
                            + relationship.targetField()
            );
        }

        return targets.get(0).get("targetId").toString();
    }

    private void updateConfiguredRelationship(
            String institutionId,
            String sourceEntity,
            String sourceEntityId,
            ResolvedRelationship relationship
    ) {
        String cypher = """
                MATCH (source:Entity {
                    institutionId: $institutionId,
                    entityType: $sourceEntity,
                    entityId: $sourceEntityId
                })
                OPTIONAL MATCH (target:Entity {
                    institutionId: $institutionId,
                    entityType: $targetEntity,
                    entityId: $targetEntityId
                })
                WITH source, target, $targetEntityId AS targetEntityId
                WHERE targetEntityId IS NULL OR target IS NOT NULL
                WITH source, target
                OPTIONAL MATCH (source)-[old:RELATED_TO {
                    institutionId: $institutionId,
                    relationshipKind: 'CONFIGURED',
                    relationshipDefinitionId: $definitionId
                }]->()
                WITH source, collect(old) AS oldRelationships
                FOREACH (oldRelationship IN oldRelationships |
                    DELETE oldRelationship
                )
                WITH source, target
                FOREACH (_ IN CASE WHEN target IS NULL THEN [] ELSE [1] END |
                    MERGE (source)-[r:RELATED_TO {
                        institutionId: $institutionId,
                        relationshipType: $relationshipType,
                        relationshipKind: 'CONFIGURED',
                        relationshipDefinitionId: $definitionId
                    }]->(target)

                    ON CREATE SET r.createdAt = datetime()
                    SET r.updatedAt = datetime()
                )

                RETURN
                    source.entityId AS sourceId,
                    target.entityId AS targetId,
                    $relationshipType AS relationshipType
                """;

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("institutionId", institutionId);
        parameters.put("sourceEntity", sourceEntity);
        parameters.put("sourceEntityId", sourceEntityId);
        parameters.put("targetEntity", relationship.targetEntity());
        parameters.put("targetEntityId", relationship.targetEntityId());
        parameters.put("relationshipType", relationship.name());
        parameters.put("definitionId", relationship.definitionId());

        neo4jClient.query(cypher)
                .bindAll(parameters)
                .fetch()
                .one()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Could not update configured relationship: "
                                + relationship.name()
                ));
    }

    private record ResolvedRelationship(
            String name,
            String targetEntity,
            String definitionId,
            String targetEntityId
    ) {}

    private Map<String, Object> validatePayload(
            List<SchemaRequest.FieldDefinition> fields,
            Map<String, Object> payload,
            boolean requireUnique
    ) {

        Map<String, Object> validated = new HashMap<>();

        Set<String> allowedFields = new HashSet<>();

        for (SchemaRequest.FieldDefinition field : fields) {

            if (!SAFE_NAME.matcher(field.name()).matches()
                    || RESERVED_FIELDS.contains(field.name())) {
                throw new IllegalArgumentException(
                        "Invalid or reserved schema field: " + field.name()
                );
            }

            if (!allowedFields.add(field.name())) {
                throw new IllegalArgumentException(
                        "Duplicate schema field: " + field.name()
                );
            }

            Object value = payload.get(field.name());

            if (value == null) {
                if (field.required() || requireUnique && field.unique()) {
                    throw new IllegalArgumentException(
                            "Required field missing: " + field.name()
                    );
                }

                continue;
            }

            validated.put(
                    field.name(),
                    validateType(field.name(), field.type(), value)
            );
        }

        // Reject fields not defined in the institution's schema
        for (String suppliedField : payload.keySet()) {
            if (!allowedFields.contains(suppliedField)) {
                throw new IllegalArgumentException(
                        "Field not defined in schema: " + suppliedField
                );
            }
        }

        return validated;
    }

    private List<SchemaRequest.FieldDefinition> readFields(EntitySchema schema) {
        try {
            return objectMapper.readValue(
                    schema.getFieldsJson(),
                    new TypeReference<List<SchemaRequest.FieldDefinition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException("Could not read entity schema.", e);
        }
    }

    private Object validateType(
            String fieldName,
            String type,
            Object value
    ) {

        return switch (type.toUpperCase()) {

            case "STRING" -> {
                if (!(value instanceof String)) {
                    throw new IllegalArgumentException(
                            fieldName + " must be a string."
                    );
                }
                yield value;
            }

            case "NUMBER" -> {
                if (!(value instanceof Number)) {
                    throw new IllegalArgumentException(
                            fieldName + " must be a number."
                    );
                }
                yield value;
            }

            case "BOOLEAN" -> {
                if (!(value instanceof Boolean)) {
                    throw new IllegalArgumentException(
                            fieldName + " must be true or false."
                    );
                }
                yield value;
            }

            case "DATE" -> {
                if (!(value instanceof String)) {
                    throw new IllegalArgumentException(
                            fieldName + " must be an ISO date string."
                    );
                }

                try {
                    yield LocalDate.parse((String) value).toString();
                } catch (Exception e) {
                    throw new IllegalArgumentException(
                            fieldName + " must use YYYY-MM-DD format."
                    );
                }
            }

            default -> throw new IllegalArgumentException(
                    "Unsupported field type: " + type
            );
        };
    }
}