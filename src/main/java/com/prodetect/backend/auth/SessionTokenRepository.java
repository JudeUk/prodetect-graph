package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.Optional;

public interface SessionTokenRepository
        extends Neo4jRepository<SessionToken, String> {

    Optional<SessionToken> findByTokenHash(String tokenHash);
}
