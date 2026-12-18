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
        // The same database lock serializes bootstrap and recovery across application instances.
        neo4j.query("""
                MERGE (lock:BootstrapLock {name: 'initial-super-admin'})
                SET lock.version = coalesce(lock.version, 0) + 1
                """).run();
        if (!users.existsByRole("PRODETECT_SUPER_ADMIN")) {
            return;
        }
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!validator.validate(new EmailConfiguration(normalized)).isEmpty()) {
            throw new IllegalStateException("SUPER_ADMIN_EMAIL must be a valid email address for recovery.");
        }
        UserAccount found = users.findByEmail(normalized)
                .orElseThrow(() -> new IllegalStateException("Configured Super Admin account was not found."));
        UserAccount user = users.lockById(found.getId())
                .orElseThrow(() -> new IllegalStateException("Configured Super Admin account was not found."));
        if (!normalized.equals(user.getEmail()) || !"PRODETECT_SUPER_ADMIN".equals(user.getRole())
                || user.getInstitutionId() != null) {
            throw new IllegalStateException("Configured account is not a valid Super Admin.");
        }
        if (!"INVITED".equals(user.getStatus())) {
            return;
        }
        Instant now = Instant.now();
        List<InvitationToken> history = tokens.findAllByUserId(user.getId());
        boolean valid = false;
        Instant lastInvitation = null;
        for (InvitationToken token : history) {
            if (token.getCreatedAt() != null
                    && (lastInvitation == null || token.getCreatedAt().isAfter(lastInvitation))) {
                lastInvitation = token.getCreatedAt();
            }
            String status = invalidStatus(token, now);
            if (status != null && !status.equals(token.getStatus())) {
                token.setStatus(status);
                tokens.save(token);
            }
            if (status == null && token.getTokenHash() != null && !token.getTokenHash().isBlank()
                    && token.getExpiresAt() != null && token.getExpiresAt().isAfter(now)
                    && Objects.equals(token.getInstitutionId(), user.getInstitutionId())) {
                valid = true;
            }
        }
        if (valid) {
            return;
        }
        if (attemptService.isCoolingDown(lastInvitation, now)) {
            LOGGER.info("Super Admin invitation recovery deferred due to cooldown.");
            return;
        }
        // Persist the attempt independently so a rolled-back mail failure cannot bypass the cooldown.
        attemptService.record(user.getId(), now);
        invitations.createInvitation(user, null);
        audit.recordForUser(null, null, "SUPER_ADMIN_INVITATION_RECOVERED", user.getId());
        LOGGER.info("Super Admin invitation recovery email submitted.");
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
