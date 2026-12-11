package com.prodetect.backend.schema;

import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.regex.Pattern;

@Component
public class RelationshipDefinitionValidator {

    private static final Pattern SAFE_NAME =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,63}");

    private final EntitySchemaRepository schemaRepository;
    private final ObjectMapper objectMapper;

    public RelationshipDefinitionValidator(
            EntitySchemaRepository schemaRepository,
            ObjectMapper objectMapper
    ) {
        this.schemaRepository = schemaRepository;
        this.objectMapper = objectMapper;
    }

    public void validate(
            String institutionId,
            String sourceEntity,
            List<SchemaRequest.FieldDefinition> sourceFields,
            SchemaRequest.RelationshipDefinition relationship
    ) {
        requireSafeName(sourceEntity, "source entity");
        requireSafeName(relationship.sourceEntity(), "relationship source entity");
        requireSafeName(relationship.name(), "relationship name");
        requireSafeName(relationship.targetEntity(), "target entity");
        requireSafeName(relationship.sourceField(), "source field");
        requireSafeName(relationship.targetField(), "target field");

        if (!sourceEntity.equals(relationship.sourceEntity())) {
            throw new IllegalArgumentException(
                    "Relationship source entity must match: " + sourceEntity
            );
        }

        SchemaRequest.FieldDefinition sourceField = sourceFields.stream()
                .filter(field -> field.name().equals(relationship.sourceField()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Relationship source field is not defined: "
                                + sourceEntity + "." + relationship.sourceField()
                ));

        List<SchemaRequest.FieldDefinition> targetFields;
        if (sourceEntity.equals(relationship.targetEntity())) {
            targetFields = sourceFields;
        } else {
            EntitySchema targetSchema = schemaRepository
                    .findByInstitutionIdAndName(
                            institutionId,
                            relationship.targetEntity()
                    )
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Relationship target entity schema not found: "
                                    + relationship.targetEntity()
                    ));
            targetFields = readFields(targetSchema.getFieldsJson());
        }

        SchemaRequest.FieldDefinition targetField = targetFields.stream()
                .filter(field -> field.name().equals(relationship.targetField()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Relationship target field is not defined: "
                                + relationship.targetEntity() + "."
                                + relationship.targetField()
                ));

        if (!targetField.unique()) {
            throw new IllegalArgumentException(
                    "Relationship target field must be unique: "
                            + relationship.targetEntity() + "."
                            + relationship.targetField()
            );
        }
        if (!sourceField.type().equalsIgnoreCase(targetField.type())) {
            throw new IllegalArgumentException(
                    "Relationship field types must match: "
                            + relationship.sourceField() + " and "
                            + relationship.targetEntity() + "."
                            + relationship.targetField()
            );
        }
    }

    private List<SchemaRequest.FieldDefinition> readFields(String fieldsJson) {
        try {
            return objectMapper.readValue(
                    fieldsJson,
                    new TypeReference<List<SchemaRequest.FieldDefinition>>() {}
            );
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Could not read relationship target schema.",
                    e
            );
        }
    }

    private void requireSafeName(String value, String description) {
        if (value == null || !SAFE_NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "Invalid relationship " + description + ": " + value
            );
        }
    }
}
