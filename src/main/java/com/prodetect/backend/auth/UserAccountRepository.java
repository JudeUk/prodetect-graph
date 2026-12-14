package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.List;
import java.util.Optional;

public interface UserAccountRepository
        extends Neo4jRepository<UserAccount, String> {

    Optional<UserAccount> findByEmail(String email);

    Optional<UserAccount> findByInstitutionIdAndEmail(
            String institutionId,
            String email
    );

    List<UserAccount> findAllByInstitutionId(String institutionId);
}