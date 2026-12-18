package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class InvitationRecoveryAttemptService {
    private static final String SCOPE = "initial-super-admin";
    private final InvitationRecoveryAttemptRepository attempts;
    private final Duration cooldown;

    public InvitationRecoveryAttemptService(InvitationRecoveryAttemptRepository attempts,
            @Value("${SUPER_ADMIN_INVITATION_RECOVERY_COOLDOWN_MINUTES:15}") long cooldownMinutes) {
        if (cooldownMinutes < 1) {
            throw new IllegalArgumentException("Invitation recovery cooldown must be at least one minute.");
        }
        this.attempts = attempts;
        this.cooldown = Duration.ofMinutes(cooldownMinutes);
    }

    public boolean isCoolingDown(Instant lastInvitation, Instant now) {
        Instant lastAttempt = attempts.findFirstByScopeOrderByAttemptedAtDesc(SCOPE)
                .map(InvitationRecoveryAttempt::getAttemptedAt).orElse(null);
        Instant latest = lastAttempt != null && (lastInvitation == null || lastAttempt.isAfter(lastInvitation))
                ? lastAttempt : lastInvitation;
        return latest != null && now.isBefore(latest.plus(cooldown));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String userId, Instant now) {
        InvitationRecoveryAttempt attempt = new InvitationRecoveryAttempt();
        attempt.setId(UUID.randomUUID().toString());
        attempt.setScope(SCOPE);
        attempt.setUserId(userId);
        attempt.setAttemptedAt(now);
        attempts.save(attempt);
    }
}
