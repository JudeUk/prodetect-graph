package com.prodetect.backend.auth;

import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SuperAdminInvitationRecoveryTest {
    private final Neo4jClient neo4j = mock(Neo4jClient.class, RETURNS_DEEP_STUBS);
    private final UserAccountRepository users = mock(UserAccountRepository.class);
    private final InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
    private final InvitationRecoveryAttemptRepository attempts = mock(InvitationRecoveryAttemptRepository.class);
    private final InvitationRecoveryAttemptService attemptService =
            spy(new InvitationRecoveryAttemptService(attempts, 15));
    private final InvitationService invitations = mock(InvitationService.class);
    private final AuditService audit = mock(AuditService.class);
    private final SuperAdminInvitationRecovery recovery = new SuperAdminInvitationRecovery(
            neo4j, users, tokens, attemptService, invitations, audit,
            Validation.buildDefaultValidatorFactory().getValidator());
    private final UserAccount user = new UserAccount();

    @BeforeEach
    void setUp() {
        user.setId("user-1");
        user.setEmail("admin@example.test");
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("INVITED");
        when(users.existsByRole("PRODETECT_SUPER_ADMIN")).thenReturn(true);
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.lockById(user.getId())).thenReturn(Optional.of(user));
    }

    @Test
    void existingValidInvitationDoesNotSendAgain() {
        InvitationToken token = token(Instant.now().plusSeconds(3600), Instant.now().minusSeconds(7200));
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(token));
        recovery.recover(user.getEmail());
        verifyNoInteractions(attemptService, invitations, audit);
    }

    @Test
    void expiredInvitationIsRecordedAndReplaced() {
        InvitationToken token = token(Instant.now().minusSeconds(100), Instant.now().minusSeconds(3600));
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(token));
        recovery.recover(user.getEmail());
        assertEquals("EXPIRED", token.getStatus());
        verify(tokens).save(token);
        verify(attemptService).record(eq(user.getId()), any());
        verify(invitations).createInvitation(user, null);
        verify(audit).recordForUser(null, null, "SUPER_ADMIN_INVITATION_RECOVERED", user.getId());
        verify(users, never()).save(any());
    }

    @Test
    void revokedInvitationIsRecordedAndReplaced() {
        InvitationToken token = token(Instant.now().plusSeconds(100), Instant.now().minusSeconds(3600));
        token.setRevokedAt(Instant.now().minusSeconds(100));
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(token));
        recovery.recover(user.getEmail());
        assertEquals("REVOKED", token.getStatus());
        verify(invitations).createInvitation(user, null);
    }

    @Test
    void activatedAccountAndMissingSuperAdminDoNothing() {
        user.setStatus("ACTIVE");
        recovery.recover(user.getEmail());
        when(users.existsByRole("PRODETECT_SUPER_ADMIN")).thenReturn(false);
        recovery.recover("");
        verifyNoInteractions(tokens, invitations, attemptService);
    }

    @Test
    void recentInvitationOrFailedAttemptEnforcesCooldown() {
        InvitationToken token = token(Instant.now().minusSeconds(1), Instant.now().minusSeconds(60));
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(token));
        recovery.recover(user.getEmail());
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of());
        InvitationRecoveryAttempt attempt = new InvitationRecoveryAttempt();
        attempt.setAttemptedAt(Instant.now().minusSeconds(60));
        when(attempts.findFirstByScopeOrderByAttemptedAtDesc("initial-super-admin")).thenReturn(Optional.of(attempt));
        recovery.recover(user.getEmail());
        verify(attemptService, never()).record(any(), any());
        verifyNoInteractions(invitations);
    }

    @Test
    void failedEmailIsNotAuditedAsSuccessAndItsAttemptDelaysRetry() {
        InvitationRecoveryAttempt attempt = new InvitationRecoveryAttempt();
        doAnswer(call -> {
            attempt.setAttemptedAt(call.getArgument(1));
            when(attempts.findFirstByScopeOrderByAttemptedAtDesc("initial-super-admin"))
                    .thenReturn(Optional.of(attempt));
            return null;
        }).when(attemptService).record(eq(user.getId()), any());
        doThrow(new IllegalStateException("Email delivery failed."))
                .when(invitations).createInvitation(user, null);
        assertThrows(IllegalStateException.class, () -> recovery.recover(user.getEmail()));
        recovery.recover(user.getEmail());
        verify(invitations, times(1)).createInvitation(user, null);
        verifyNoInteractions(audit);
    }

    @Test
    void wrongRoleAndExplicitlyInvalidStatusAreNotAcceptedAsValid() {
        user.setRole("ANALYST");
        assertThrows(IllegalStateException.class, () -> recovery.recover(user.getEmail()));
        user.setRole("PRODETECT_SUPER_ADMIN");
        InvitationToken token = token(Instant.now().plusSeconds(3600), Instant.now().minusSeconds(3600));
        token.setStatus("REVOKED");
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(token));
        recovery.recover(user.getEmail());
        verify(invitations).createInvitation(user, null);
    }

    private InvitationToken token(Instant expiry, Instant created) {
        InvitationToken token = new InvitationToken();
        token.setUserId(user.getId());
        token.setTokenHash("hash");
        token.setExpiresAt(expiry);
        token.setCreatedAt(created);
        return token;
    }
}
