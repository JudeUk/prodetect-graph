package com.prodetect.backend.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class InstitutionService {

    private static final Set<String> TYPES = Set.of(
            "BANK", "FINTECH", "PAYMENT_SERVICE_PROVIDER", "OTHER"
    );
    private static final Set<String> STATUSES =
            Set.of("ACTIVE", "PENDING", "SUSPENDED");

    private final InstitutionRepository repository;
    private final AuditService auditService;

    public InstitutionService(
            InstitutionRepository repository,
            AuditService auditService
    ) {
        this.repository = repository;
        this.auditService = auditService;
    }

    @Transactional
    public Institution create(
            AuthRequests.InstitutionRequest request,
            String actorUserId
    ) {
        validateRequest(request);
        String email = normalizeEmail(request.officialEmail());
        if (repository.findByOfficialEmail(email).isPresent()) {
            throw new IllegalArgumentException(
                    "An institution with this official email already exists."
            );
        }

        Instant now = Instant.now();
        Institution institution = new Institution();
        institution.setId(UUID.randomUUID().toString());
        institution.setName(request.name().trim());
        institution.setInstitutionType(
                request.institutionType().trim().toUpperCase(Locale.ROOT)
        );
        institution.setCountry(request.country().trim());
        institution.setOfficialEmail(email);
        institution.setContactPerson(request.contactPerson().trim());
        institution.setStatus(
                request.status().trim().toUpperCase(Locale.ROOT)
        );
        institution.setCreatedAt(now);
        institution.setUpdatedAt(now);
        Institution saved = repository.save(institution);
        auditService.record(actorUserId, saved.getId(), "INSTITUTION_CREATED");
        return saved;
    }

    @Transactional(readOnly = true)
    public List<Institution> list() {
        return repository.findAll();
    }

    @Transactional(readOnly = true)
    public Institution get(String institutionId) {
        return repository.findById(institutionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Institution not found."
                ));
    }

    @Transactional
    public Institution update(
            String institutionId,
            AuthRequests.InstitutionRequest request,
            String actorUserId
    ) {
        validateRequest(request);
        Institution institution = lock(institutionId);
        String email = normalizeEmail(request.officialEmail());
        repository.findByOfficialEmail(email).ifPresent(existing -> {
            if (!existing.getId().equals(institutionId)) {
                throw new IllegalArgumentException(
                        "An institution with this official email already exists."
                );
            }
        });
        institution.setName(request.name().trim());
        institution.setInstitutionType(
                request.institutionType().trim().toUpperCase(Locale.ROOT)
        );
        institution.setCountry(request.country().trim());
        institution.setOfficialEmail(email);
        institution.setContactPerson(request.contactPerson().trim());
        institution.setStatus(
                request.status().trim().toUpperCase(Locale.ROOT)
        );
        institution.setUpdatedAt(Instant.now());
        Institution saved = repository.save(institution);
        auditService.record(actorUserId, institutionId, "INSTITUTION_UPDATED");
        return saved;
    }

    @Transactional
    public Institution setStatus(
            String institutionId,
            String status,
            String actorUserId
    ) {
        String normalized = status.trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(normalized)) {
            throw new IllegalArgumentException(
                    "Institution status must be ACTIVE, PENDING, or SUSPENDED."
            );
        }
        Institution institution = lock(institutionId);
        institution.setStatus(normalized);
        institution.setUpdatedAt(Instant.now());
        Institution saved = repository.save(institution);
        auditService.record(actorUserId, institutionId,
                "INSTITUTION_STATUS_" + normalized);
        return saved;
    }

    private void validateRequest(AuthRequests.InstitutionRequest request) {
        String institutionType =
                request.institutionType().trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(institutionType)) {
            throw new IllegalArgumentException(
                    "Institution type must be BANK, FINTECH, "
                            + "PAYMENT_SERVICE_PROVIDER, or OTHER."
            );
        }

        String status = request.status().trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(status)) {
            throw new IllegalArgumentException(
                    "Institution status must be ACTIVE, PENDING, or SUSPENDED."
            );
        }
    }

    private Institution lock(String institutionId) {
        return repository.lockById(institutionId)
                .orElseThrow(() -> new IllegalArgumentException("Institution not found."));
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}