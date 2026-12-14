package com.prodetect.backend.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ApiKeyService {

    private final ApiKeyRepository apiKeyRepository;
    private final InstitutionRepository institutionRepository;
    private final AuditService auditService;

    public ApiKeyService(
            ApiKeyRepository apiKeyRepository,
            InstitutionRepository institutionRepository,
            AuditService auditService
    ) {
        this.apiKeyRepository = apiKeyRepository;
        this.institutionRepository = institutionRepository;
        this.auditService = auditService;
    }

    @Transactional
    public AuthRequests.ApiKeyResponse create(
            String institutionId,
            String name
    ) {
        return create(institutionId, name, null);
    }

    @Transactional
    public AuthRequests.ApiKeyResponse create(
            String institutionId,
            String name,
            String actorUserId
    ) {
        Institution institution = institutionRepository.findById(institutionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Institution not found."
                ));
        if (!"ACTIVE".equals(institution.getStatus())) {
            throw new IllegalArgumentException(
                    "Institution is not active."
            );
        }
        String rawKey = "pd_live_" + SecurityHash.randomToken(32);
        String hash = SecurityHash.sha256(rawKey);
        Instant now = Instant.now();
        ApiKey key = new ApiKey();
        key.setId(UUID.randomUUID().toString());
        key.setInstitutionId(institutionId);
        key.setName(name.trim());
        key.setKeyHash(hash);
        key.setKeyPrefix(rawKey.substring(0, Math.min(12, rawKey.length())));
        key.setStatus("ACTIVE");
        key.setCreatedAt(now);
        key.setUpdatedAt(now);
        ApiKey saved = apiKeyRepository.save(key);
        auditService.record(
                actorUserId,
                institutionId,
                "API_KEY_CREATED"
        );
        return new AuthRequests.ApiKeyResponse(
                saved.getId(),
                saved.getName(),
                rawKey,
                saved.getKeyPrefix(),
                saved.getStatus()
        );
    }

    @Transactional(readOnly = true)
    public List<ApiKey> list(String institutionId) {
        return apiKeyRepository.findAllByInstitutionId(institutionId);
    }

    @Transactional
    public void revoke(String institutionId, String keyId) {
        revoke(institutionId, keyId, null);
    }

    @Transactional
    public void revoke(
            String institutionId,
            String keyId,
            String actorUserId
    ) {
        ApiKey key = apiKeyRepository.findById(keyId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "API key not found."
                ));
        if (!institutionId.equals(key.getInstitutionId())) {
            throw new IllegalArgumentException("API key access denied.");
        }
        key.setStatus("REVOKED");
        key.setRevokedAt(Instant.now());
        key.setUpdatedAt(Instant.now());
        apiKeyRepository.save(key);
        auditService.record(
                actorUserId,
                institutionId,
                "API_KEY_REVOKED"
        );
    }

    @Transactional
    public AuthenticatedIdentity authenticate(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new IllegalArgumentException("API key is required.");
        }
        ApiKey key = apiKeyRepository.findByKeyHash(
                        SecurityHash.sha256(rawKey))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invalid API key."
                ));
        if (!"ACTIVE".equals(key.getStatus())) {
            throw new IllegalArgumentException("API key has been revoked.");
        }
        Institution institution = institutionRepository.findById(
                        key.getInstitutionId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Institution not found."
                ));
        if (!"ACTIVE".equals(institution.getStatus())) {
            throw new IllegalArgumentException("Institution is not active.");
        }
        key.setLastUsedAt(Instant.now());
        key.setUpdatedAt(Instant.now());
        apiKeyRepository.save(key);
        return new AuthenticatedIdentity(
                null,
                key.getInstitutionId(),
                "API_KEY",
                "ACTIVE"
        );
    }
}
