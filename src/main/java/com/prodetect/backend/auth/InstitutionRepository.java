package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.Optional;

public interface InstitutionRepository
        extends Neo4jRepository<Institution, String> {

    Optional<Institution> findByOfficialEmail(String officialEmail);
}