package com.prodetect.backend.auth;

import org.springframework.data.neo4j.core.schema.Id;
import org.springframework.data.neo4j.core.schema.Node;

import java.time.Instant;

@Node("AuditEvent")
public class AuditEvent {

    @Id
    private String id;
    private String actorUserId;
    private String institutionId;
    private String targetUserId;
    private String action;
    private Instant createdAt;

    public AuditEvent() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getActorUserId() { return actorUserId; }
    public void setActorUserId(String actorUserId) {
        this.actorUserId = actorUserId;
    }
    public String getInstitutionId() { return institutionId; }
    public void setInstitutionId(String institutionId) {
        this.institutionId = institutionId;
    }
    public String getTargetUserId() { return targetUserId; }
    public void setTargetUserId(String targetUserId) {
        this.targetUserId = targetUserId;
    }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}