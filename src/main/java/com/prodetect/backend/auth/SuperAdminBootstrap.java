package com.prodetect.backend.auth;

import jakarta.validation.Validator;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class SuperAdminBootstrap {
    private static final Logger LOGGER = LoggerFactory.getLogger(SuperAdminBootstrap.class);
    private final Neo4jClient neo4jClient;
    private final UserAccountRepository users;
    private final InvitationService invitations;
    private final InvitationRecoveryAttemptService attempts;
    private final Validator validator;

    public SuperAdminBootstrap(Neo4jClient neo4jClient, UserAccountRepository users,
                               InvitationService invitations, InvitationRecoveryAttemptService attempts,
                               Validator validator) {
        this.neo4jClient = neo4jClient;
        this.users = users;
        this.invitations = invitations;
        this.attempts = attempts;
        this.validator = validator;
    }

    private record EmailConfiguration(@NotBlank @Email String email) {}

    @Transactional
    public void initialize(String email) {
        neo4jClient.query("""
                MERGE (lock:BootstrapLock {name: 'initial-super-admin'})
                SET lock.version = coalesce(lock.version, 0) + 1
                """).run();
        if (users.existsByRole("PRODETECT_SUPER_ADMIN")) {
            return;
        }
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (!validator.validate(new EmailConfiguration(normalized)).isEmpty()) {
            throw new IllegalStateException("SUPER_ADMIN_EMAIL must be a valid email address.");
        }
        if (users.findByEmail(normalized).isPresent()) {
            throw new IllegalStateException("SUPER_ADMIN_EMAIL is already assigned to an account.");
        }
        Instant now = Instant.now();
        if (attempts.isCoolingDown(null, now)) {
            LOGGER.info("Initial Super Admin invitation deferred due to cooldown.");
            return;
        }
        attempts.record(null, now);
        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID().toString());
        user.setFirstName("ProDetect");
        user.setLastName("Admin");
        user.setEmail(normalized);
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("INVITED");
        user.setInvitedAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        users.save(user);
        invitations.createInvitation(user, null);
    }
}
