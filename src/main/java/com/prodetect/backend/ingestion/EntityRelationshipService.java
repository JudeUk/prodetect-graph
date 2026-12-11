package com.prodetect.backend.ingestion;

import com.prodetect.backend.schema.EntitySchema;
import com.prodetect.backend.schema.EntitySchemaRepository;
import com.prodetect.backend.schema.RelationshipDefinitionValidator;
import com.prodetect.backend.schema.SchemaRequest;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class EntityRelationshipService {

    private final EntitySchemaRepository schemaRepository;
    private final RelationshipDefinitionValidator relationshipValidator;
    private final Neo4jClient neo4jClient;
    private final ObjectMapper objectMapper;

    public EntityRelationshipService(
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

    @Transactional(readOnly = true)
    public List<SchemaRequest.RelationshipDefinition> listDefinitions(
            String institutionId,
            String sourceEntity
    ) {
        return readDefinitions(findSourceSchema(institutionId, sourceEntity));
    }

    @Transactional
    public SchemaRequest.RelationshipDefinition createDefinition(
            String institutionId,
            String sourceEntity,
            SchemaRequest.RelationshipDefinition definition
    ) {
        EntitySchema sourceSchema = findSourceSchema(institutionId, sourceEntity);
        validateDefinition(institutionId, sourceEntity, sourceSchema, definition);

        List<SchemaRequest.RelationshipDefinition> definitions =
                new ArrayList<>(readDefinitions(sourceSchema));
        if (definitions.stream().anyMatch(existing ->
                existing.name().equals(definition.name()))) {
            throw new IllegalArgumentException(
                    "Relationship definition already exists: " + definition.name()
            );
        }

        definitions.add(definition);
        saveDefinitions(sourceSchema, definitions);
        return definition;
    }

    @Transactional
    public SchemaRequest.RelationshipDefinition updateDefinition(
            String institutionId,
            String sourceEntity,
            String relationshipName,
            SchemaRequest.RelationshipDefinition definition
    ) {
        if (!relationshipName.equals(definition.name())) {
            throw new IllegalArgumentException(
                    "Relationship name in the path must match the request."
            );
        }

        EntitySchema sourceSchema = findSourceSchema(institutionId, sourceEntity);
        validateDefinition(institutionId, sourceEntity, sourceSchema, definition);

        List<SchemaRequest.RelationshipDefinition> definitions =
                new ArrayList<>(readDefinitions(sourceSchema));
        int index = findDefinitionIndex(definitions, relationshipName);
        definitions.set(index, definition);
        saveDefinitions(sourceSchema, definitions);
        return definition;
    }

    @Transactional
    public void deleteDefinition(
            String institutionId,
            String sourceEntity,
            String relationshipName
    ) {
        EntitySchema sourceSchema = findSourceSchema(institutionId, sourceEntity);
        List<SchemaRequest.RelationshipDefinition> definitions =
                new ArrayList<>(readDefinitions(sourceSchema));
        int index = findDefinitionIndex(definitions, relationshipName);
        definitions.remove(index);
        saveDefinitions(sourceSchema, definitions);

        neo4jClient.query("""
                MATCH ()-[relationship:RELATED_TO {
                    institutionId: $institutionId,
                    relationshipKind: 'CONFIGURED',
                    relationshipDefinitionId: $definitionId
                }]-()
                DELETE relationship
                """)
                .bindAll(Map.of(
                        "institutionId", institutionId,
                        "definitionId", definitionId(sourceEntity, relationshipName)
                ))
                .run();
    }

    private void validateDefinition(
            String institutionId,
            String sourceEntity,
            EntitySchema sourceSchema,
            SchemaRequest.RelationshipDefinition definition
    ) {
        relationshipValidator.validate(
                institutionId,
                sourceEntity,
                readFields(sourceSchema),
                definition
        );
    }

    private EntitySchema findSourceSchema(String institutionId, String sourceEntity) {
        return schemaRepository
                .findByInstitutionIdAndName(institutionId, sourceEntity)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Source entity schema not found: " + sourceEntity
                ));
    }

    private List<SchemaRequest.RelationshipDefinition> readDefinitions(
            EntitySchema schema
    ) {
        String relationshipsJson = schema.getRelationshipsJson();
        if (relationshipsJson == null || relationshipsJson.isBlank()) {
            return List.of();
        }
        try {
            List<SchemaRequest.RelationshipDefinition> definitions =
                    objectMapper.readValue(
                            relationshipsJson,
                            new TypeReference<List<SchemaRequest.RelationshipDefinition>>() {}
                    );
            return definitions.stream()
                    .map(definition -> definition.sourceEntity() == null
                            ? new SchemaRequest.RelationshipDefinition(
                                    schema.getName(),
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
    }

    private List<SchemaRequest.FieldDefinition> readFields(EntitySchema schema) {
        try {
            return objectMapper.readValue(
                    schema.getFieldsJson(),
                    new TypeReference<List<SchemaRequest.FieldDefinition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not read source entity schema.",
                    e
            );
        }
    }

    private void saveDefinitions(
            EntitySchema sourceSchema,
            List<SchemaRequest.RelationshipDefinition> definitions
    ) {
        sourceSchema.setRelationshipsJson(objectMapper.writeValueAsString(definitions));
        schemaRepository.save(sourceSchema);
    }

    private int findDefinitionIndex(
            List<SchemaRequest.RelationshipDefinition> definitions,
            String relationshipName
    ) {
        for (int i = 0; i < definitions.size(); i++) {
            if (definitions.get(i).name().equals(relationshipName)) {
                return i;
            }
        }
        throw new IllegalArgumentException(
                "Relationship definition not found: " + relationshipName
        );
    }

    public static String definitionId(String sourceEntity, String relationshipName) {
        return sourceEntity + "." + relationshipName;
    }
}
