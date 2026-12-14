package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.List;
import java.util.Optional;

public interface ApiKeyRepository
        extends Neo4jRepository<ApiKey, String> {

    Optional<ApiKey> findByKeyHash(String keyHash);

    List<ApiKey> findAllByInstitutionId(String institutionId);
}