package com.prodetect.backend.auth;

import org.springframework.data.neo4j.repository.Neo4jRepository;
import org.springframework.data.neo4j.repository.query.Query;

import java.util.Optional;

public interface InstitutionRepository
        extends Neo4jRepository<Institution, String> {

    @Query("""
            MATCH (institution:Institution {id: $id})
            SET institution.lockVersion = coalesce(institution.lockVersion, 0) + 1
            RETURN institution
            """)
    Optional<Institution> lockById(String id);

    Optional<Institution> findByOfficialEmail(String officialEmail);
}