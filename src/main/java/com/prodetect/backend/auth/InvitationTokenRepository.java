package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.List;
import java.util.Optional;

public interface InvitationTokenRepository
        extends Neo4jRepository<InvitationToken, String> {

    Optional<InvitationToken> findByTokenHash(String tokenHash);

    List<InvitationToken> findAllByUserId(String userId);
}