package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;

public interface AuditEventRepository
        extends Neo4jRepository<AuditEvent, String> {}