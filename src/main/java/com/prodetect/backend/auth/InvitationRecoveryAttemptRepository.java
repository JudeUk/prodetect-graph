package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.Optional;

public interface InvitationRecoveryAttemptRepository
        extends Neo4jRepository<InvitationRecoveryAttempt, String> {
    Optional<InvitationRecoveryAttempt> findFirstByScopeOrderByAttemptedAtDesc(String scope);
}
