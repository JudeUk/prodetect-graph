package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;

import java.util.List;
import java.util.Optional;

public interface InvitationTokenRepository
        extends Neo4jRepository<InvitationToken, String> {

    Optional<InvitationToken> findByTokenHash(String tokenHash);

    @Query("""
            MATCH (token:InvitationToken {tokenHash: $tokenHash})
            SET token.lockVersion = coalesce(token.lockVersion, 0) + 1
            RETURN token
            """)
    Optional<InvitationToken> lockByTokenHash(String tokenHash);

    List<InvitationToken> findAllByUserId(String userId);
}