package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;

import java.util.List;
import java.util.Optional;

public interface UserAccountRepository
        extends Neo4jRepository<UserAccount, String> {

    Optional<UserAccount> findByEmail(String email);

    boolean existsByRole(String role);

    @Query("""
            MATCH (user:UserAccount {id: $id})
            SET user.lockVersion = coalesce(user.lockVersion, 0) + 1
            RETURN user
            """)
    Optional<UserAccount> lockById(String id);

    Optional<UserAccount> findByInstitutionIdAndEmail(
            String institutionId,
            String email
    );

    List<UserAccount> findAllByInstitutionId(String institutionId);
}