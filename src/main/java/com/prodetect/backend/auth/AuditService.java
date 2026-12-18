package com.prodetect.backend.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class AuditService {

    private final AuditEventRepository repository;

    public AuditService(AuditEventRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void record(String actorUserId, String institutionId, String action) {
        recordForUser(actorUserId, institutionId, action, null);
    }

    @Transactional
    public void recordForUser(String actorUserId, String institutionId, String action,
                              String targetUserId) {
        AuditEvent event = new AuditEvent();
        event.setId(UUID.randomUUID().toString());
        event.setActorUserId(actorUserId);
        event.setInstitutionId(institutionId);
        event.setTargetUserId(targetUserId);
        event.setAction(action);
        event.setCreatedAt(Instant.now());
        repository.save(event);
    }
}