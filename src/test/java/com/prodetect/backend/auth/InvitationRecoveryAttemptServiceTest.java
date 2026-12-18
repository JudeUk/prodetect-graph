package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvitationRecoveryAttemptServiceTest {
    private final InvitationRecoveryAttemptRepository attempts = mock(InvitationRecoveryAttemptRepository.class);
    private final InvitationRecoveryAttemptService service = new InvitationRecoveryAttemptService(attempts, 15);

    @Test
    void cooldownUsesLatestAttemptOrInvitationAtExactBoundary() {
        Instant now = Instant.parse("2026-01-01T12:00:00Z");
        assertFalse(service.isCoolingDown(null, now));
        assertFalse(service.isCoolingDown(now.minusSeconds(900), now));
        assertTrue(service.isCoolingDown(now.minusSeconds(899), now));

        InvitationRecoveryAttempt attempt = new InvitationRecoveryAttempt();
        attempt.setAttemptedAt(now.minusSeconds(60));
        when(attempts.findFirstByScopeOrderByAttemptedAtDesc("initial-super-admin"))
                .thenReturn(Optional.of(attempt));
        assertTrue(service.isCoolingDown(now.minusSeconds(3600), now));
        assertFalse(service.isCoolingDown(null, now.plusSeconds(840)));
    }

    @Test
    void rejectsNonpositiveCooldownAndStoresAttemptWithoutSecrets() {
        assertThrows(IllegalArgumentException.class, () -> new InvitationRecoveryAttemptService(attempts, 0));
        Instant now = Instant.parse("2026-01-01T12:00:00Z");
        service.record(null, now);
        var saved = org.mockito.ArgumentCaptor.forClass(InvitationRecoveryAttempt.class);
        verify(attempts).save(saved.capture());
        assertEquals("initial-super-admin", saved.getValue().getScope());
        assertNull(saved.getValue().getUserId());
        assertEquals(now, saved.getValue().getAttemptedAt());
    }
}
