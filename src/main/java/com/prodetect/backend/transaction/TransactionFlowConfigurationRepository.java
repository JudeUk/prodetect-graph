
package com.prodetect.backend.transaction;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.List;
import java.util.Optional;

public interface TransactionFlowConfigurationRepository
        extends Neo4jRepository<TransactionFlowConfiguration, String> {

    List<TransactionFlowConfiguration> findAllByInstitutionId(String institutionId);

    Optional<TransactionFlowConfiguration> findByInstitutionIdAndName(
            String institutionId,
            String name
    );
}
