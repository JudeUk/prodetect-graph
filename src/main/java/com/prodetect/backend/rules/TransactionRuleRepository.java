package com.prodetect.backend.rules;

import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.List;
import java.util.Optional;

public interface TransactionRuleRepository
        extends Neo4jRepository<TransactionRule, String> {

    List<TransactionRule> findAllByInstitutionId(String institutionId);

    List<TransactionRule> findAllByInstitutionIdAndEnabledTrue(String institutionId);

    Optional<TransactionRule> findByInstitutionIdAndId(
            String institutionId,
            String id
    );
}
