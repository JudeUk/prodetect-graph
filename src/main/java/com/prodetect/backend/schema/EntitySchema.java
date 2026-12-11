package com.prodetect.backend.schema;

import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;

import java.time.Instant;

@Node("EntitySchema")
public class EntitySchema {

    @Id
    private String id;

    private String institutionId;
    private String name;
    private String label;

    // JSON strings keep configurable fields and relationship definitions
    // together in a single Neo4j node.
    private String fieldsJson;
    private String relationshipsJson;

    private Instant createdAt;

    public EntitySchema() {}

    public EntitySchema(
            String id,
            String institutionId,
            String name,
            String label,
            String fieldsJson,
            String relationshipsJson,
            Instant createdAt
    ) {
        this.id = id;
        this.institutionId = institutionId;
        this.name = name;
        this.label = label;
        this.fieldsJson = fieldsJson;
        this.relationshipsJson = relationshipsJson;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getInstitutionId() {
        return institutionId;
    }

    public String getName() {
        return name;
    }

    public String getLabel() {
        return label;
    }

    public String getFieldsJson() {
        return fieldsJson;
    }

    public String getRelationshipsJson() {
        return relationshipsJson;
    }

    public void setRelationshipsJson(String relationshipsJson) {
        this.relationshipsJson = relationshipsJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
