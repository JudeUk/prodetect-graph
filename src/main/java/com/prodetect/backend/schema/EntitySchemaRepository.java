package com.prodetect.backend.schema;

import org.springframework.data.neo4j.repository.Neo4jRepository;
import java.util.List;
import java.util.Optional;

public interface EntitySchemaRepository
        extends Neo4jRepository<EntitySchema, String> {

    List<EntitySchema> findAllByInstitutionId(String institutionId);

    Optional<EntitySchema> findByInstitutionIdAndName(
            String institutionId,
            String name
    );
}