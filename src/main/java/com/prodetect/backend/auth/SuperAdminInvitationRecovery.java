package com.prodetect.backend.auth;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Service
public class SuperAdminInvitationRecovery {
    private static final Logger LOGGER = LoggerFactory.getLogger(SuperAdminInvitationRecovery.class);

    private final Neo4jClient neo4j;
    private final UserAccountRepository users;
    private final InvitationTokenRepository tokens;
    private final InvitationRecoveryAttemptService attemptService;
    private final InvitationService invitations;
    private final AuditService audit;
    private final Validator validator;

    public SuperAdminInvitationRecovery(Neo4jClient neo4j, UserAccountRepository users,
                                        InvitationTokenRepository tokens,
                                        InvitationRecoveryAttemptService attemptService,
                                        InvitationService invitations, AuditService audit, Validator validator) {
        this.neo4j = neo4j;
        this.users = users;
        this.tokens = tokens;
        this.attemptService = attemptService;
        this.invitations = invitations;
        this.audit = audit;
        this.validator = validator;
    }

    private record EmailConfiguration(@NotBlank @Email String email) {}

    @Transactional
    public void recover(String email) {
        LOGGER.info("{}Recovery method entered.", RecoveryDiagnostics.PREFIX);
        RecoveryDiagnostics.logTransactionCompletion(LOGGER, "Recovery");
        try {
            recoverWithinTransaction(email);
            LOGGER.info("{}Recovery method completed; transaction completion pending.", RecoveryDiagnostics.PREFIX);
        } catch (RuntimeException failure) {
            LOGGER.error("{}Recovery method failed ({}); exception details redacted.",
                    RecoveryDiagnostics.PREFIX, failure.getClass().getName(), RecoveryDiagnostics.sanitized(failure));
            throw failure;
        }
    }

    private void recoverWithinTransaction(String email) {
        // The same database lock serializes bootstrap and recovery across application instances.
        LOGGER.info("{}Acquiring bootstrap lock.", RecoveryDiagnostics.PREFIX);
        neo4j.query("""
                MERGE (lock:BootstrapLock {name: 'initial-super-admin'})
                SET lock.version = coalesce(lock.version, 0) + 1
                """).run();
        LOGGER.info("{}Bootstrap lock acquired.", RecoveryDiagnostics.PREFIX);
        LOGGER.info("{}Checking whether a Super Admin exists.", RecoveryDiagnostics.PREFIX);
        boolean exists = users.existsByRole("PRODETECT_SUPER_ADMIN");
        LOGGER.info("{}Super Admin existence check completed: exists={}.", RecoveryDiagnostics.PREFIX, exists);
        if (!exists) {
            LOGGER.warn("{}Recovery skipped: no Super Admin exists.", RecoveryDiagnostics.PREFIX);
            return;
        }
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        LOGGER.info("{}Validating configured Super Admin email.", RecoveryDiagnostics.PREFIX);
        boolean emailValid = validator.validate(new EmailConfiguration(normalized)).isEmpty();
        LOGGER.info("{}Configured email validation completed: valid={}.", RecoveryDiagnostics.PREFIX, emailValid);
        if (!emailValid) {
            LOGGER.error("{}Recovery stopped: configured Super Admin email is invalid.", RecoveryDiagnostics.PREFIX);
            throw new IllegalStateException("SUPER_ADMIN_EMAIL must be a valid email address for recovery.");
        }
        LOGGER.info("{}Looking up configured Super Admin account.", RecoveryDiagnostics.PREFIX);
        UserAccount found = users.findByEmail(normalized)
                .orElseThrow(() -> {
                    LOGGER.error("{}Recovery stopped: configured account not found.", RecoveryDiagnostics.PREFIX);
                    return new IllegalStateException("Configured Super Admin account was not found.");
                });
        LOGGER.info("{}Configured account lookup succeeded; acquiring account lock.", RecoveryDiagnostics.PREFIX);
        UserAccount user = users.lockById(found.getId())
                .orElseThrow(() -> {
                    LOGGER.error("{}Recovery stopped: configured account not found when locking.",
                            RecoveryDiagnostics.PREFIX);
                    return new IllegalStateException("Configured Super Admin account was not found.");
                });
        LOGGER.info("{}Account lock acquired; role={}, status={}.", RecoveryDiagnostics.PREFIX,
                RecoveryDiagnostics.knownValue(user.getRole(),
                        Set.of("PRODETECT_SUPER_ADMIN", "INSTITUTION_ADMIN", "ANALYST")),
                RecoveryDiagnostics.knownValue(user.getStatus(),
                        Set.of("INVITED", "ACTIVE", "DEACTIVATED", "SUSPENDED")));
        if (!normalized.equals(user.getEmail()) || !"PRODETECT_SUPER_ADMIN".equals(user.getRole())
                || user.getInstitutionId() != null) {
            LOGGER.error("{}Recovery stopped: configured account is not a valid Super Admin.", RecoveryDiagnostics.PREFIX);
            throw new IllegalStateException("Configured account is not a valid Super Admin.");
        }
        if (!"INVITED".equals(user.getStatus())) {
            LOGGER.warn("{}Recovery skipped: account is not INVITED.", RecoveryDiagnostics.PREFIX);
            return;
        }
        Instant now = Instant.now();
        LOGGER.info("{}Loading invitation history.", RecoveryDiagnostics.PREFIX);
        List<InvitationToken> history = tokens.findAllByUserId(user.getId());
        LOGGER.info("{}Invitation history loaded: count={}.", RecoveryDiagnostics.PREFIX, history.size());
        boolean valid = false;
        Instant lastInvitation = null;
        for (InvitationToken token : history) {
            if (token.getCreatedAt() != null
                    && (lastInvitation == null || token.getCreatedAt().isAfter(lastInvitation))) {
                lastInvitation = token.getCreatedAt();
            }
            String status = invalidStatus(token, now);
            boolean tokenValid = status == null && token.getTokenHash() != null && !token.getTokenHash().isBlank()
                    && token.getExpiresAt() != null && token.getExpiresAt().isAfter(now)
                    && Objects.equals(token.getInstitutionId(), user.getInstitutionId());
            LOGGER.info("{}Invitation id={}, status={}, createdAt={}, expiresAt={}, classification={}.",
                    RecoveryDiagnostics.PREFIX, RecoveryDiagnostics.invitationId(token.getId()),
                    RecoveryDiagnostics.knownValue(token.getStatus(), Set.of("PENDING", "USED", "REVOKED", "EXPIRED")),
                    token.getCreatedAt(), token.getExpiresAt(),
                    status != null ? status : tokenValid ? "VALID" : "INVALID");
            if (status != null && !status.equals(token.getStatus())) {
                LOGGER.info("{}Updating invitation classification to {}.", RecoveryDiagnostics.PREFIX, status);
                token.setStatus(status);
                tokens.save(token);
                LOGGER.info("{}Invitation classification updated; transaction completion pending.",
                        RecoveryDiagnostics.PREFIX);
            }
            if (tokenValid) {
                valid = true;
            }
        }
        LOGGER.info("{}Invitation validity check completed: validFound={}.", RecoveryDiagnostics.PREFIX, valid);
        if (valid) {
            LOGGER.warn("{}Recovery skipped: a valid unused invitation exists.", RecoveryDiagnostics.PREFIX);
            return;
        }
        LOGGER.info("{}Checking whether recovery is deferred by cooldown.", RecoveryDiagnostics.PREFIX);
        if (attemptService.isCoolingDown(lastInvitation, now)) {
            LOGGER.warn("{}Recovery deferred: cooldown is active.", RecoveryDiagnostics.PREFIX);
            return;
        }
        LOGGER.info("{}Recovery is not deferred; recording recovery attempt.", RecoveryDiagnostics.PREFIX);
        // Persist the attempt independently so a rolled-back mail failure cannot bypass the cooldown.
        attemptService.record(user.getId(), now);
        LOGGER.info("{}Recovery attempt recording completed.", RecoveryDiagnostics.PREFIX);
        LOGGER.info("{}Replacement invitation creation started.", RecoveryDiagnostics.PREFIX);
        invitations.createInvitation(user, null);
        LOGGER.info("{}Replacement invitation creation completed; transaction completion pending.", RecoveryDiagnostics.PREFIX);
        LOGGER.info("{}Recording recovery audit event.", RecoveryDiagnostics.PREFIX);
        audit.recordForUser(null, null, "SUPER_ADMIN_INVITATION_RECOVERED", user.getId());
        LOGGER.info("{}Recovery audit event recorded; transaction completion pending.", RecoveryDiagnostics.PREFIX);
    }

    private String invalidStatus(InvitationToken token, Instant now) {
        if (token.getUsedAt() != null || "USED".equals(token.getStatus())) {
            return "USED";
        }
        if ("EXPIRED".equals(token.getStatus())) {
            return "EXPIRED";
        }
        if (token.getRevokedAt() != null || "REVOKED".equals(token.getStatus())) {
            return "REVOKED";
        }
        if (token.getExpiresAt() == null) {
            return "REVOKED";
        }
        if (!token.getExpiresAt().isAfter(now)) {
            return "EXPIRED";
        }
        return null;
    }
}
