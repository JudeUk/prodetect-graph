package com.prodetect.backend.auth;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SuperAdminBootstrapTest {
    private final Neo4jClient client = mock(Neo4jClient.class, RETURNS_DEEP_STUBS);
    private final UserAccountRepository users = mock(UserAccountRepository.class);
    private final InvitationService invitations = mock(InvitationService.class);
    private final InvitationRecoveryAttemptService attempts = mock(InvitationRecoveryAttemptService.class);
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    private final SuperAdminBootstrap bootstrap =
            new SuperAdminBootstrap(client, users, invitations, attempts, validator);

    @Test
    void createsInvitedSuperAdminWithoutPassword() {
        bootstrap.initialize(" Admin@Example.test ");
        var user = org.mockito.ArgumentCaptor.forClass(UserAccount.class);
        verify(users).save(user.capture());
        assertEquals("admin@example.test", user.getValue().getEmail());
        assertEquals("PRODETECT_SUPER_ADMIN", user.getValue().getRole());
        assertEquals("INVITED", user.getValue().getStatus());
        assertNull(user.getValue().getPasswordHash());
        assertNull(user.getValue().getInstitutionId());
        verify(invitations).createInvitation(user.getValue(), null);
        verify(attempts).record(isNull(), any());
    }

    @Test
    void existingSuperAdminSkipsEvenInvalidEmail() {
        when(users.existsByRole("PRODETECT_SUPER_ADMIN")).thenReturn(true);
        bootstrap.initialize("");
        verify(users, never()).save(any());
        verifyNoInteractions(invitations);
    }

    @Test
    void rejectsMissingOrInvalidEmailAndExistingAccount() {
        assertThrows(IllegalStateException.class, () -> bootstrap.initialize(""));
        assertThrows(IllegalStateException.class, () -> bootstrap.initialize("not-an-email"));
        when(users.findByEmail("taken@example.test")).thenReturn(Optional.of(new UserAccount()));
        assertThrows(IllegalStateException.class, () -> bootstrap.initialize("taken@example.test"));
        verify(users, never()).save(any());
    }

    @Test
    void deliveryFailurePropagates() {
        doThrow(new IllegalStateException("Email delivery failed."))
                .when(invitations).createInvitation(any(), isNull());
        assertThrows(IllegalStateException.class,
                () -> bootstrap.initialize("admin@example.test"));
        verify(attempts).record(isNull(), any());
    }

    @Test
    void initialCreationRespectsCooldownAfterFailure() {
        when(attempts.isCoolingDown(isNull(), any())).thenReturn(true);
        bootstrap.initialize("admin@example.test");
        verify(users, never()).save(any());
        verifyNoInteractions(invitations);
        verify(attempts, never()).record(any(), any());
    }

    @Test
    void disabledBootstrapDoesNotTouchDatabase() {
        BootstrapService runner = new BootstrapService(
                client, bootstrap, mock(SuperAdminInvitationRecovery.class), false, false, "");
        runner.run(null);
        verifyNoInteractions(client, users, invitations);
    }

    @Test
    void recoveryCanRunWithoutEnablingAccountCreation() {
        SuperAdminInvitationRecovery recovery = mock(SuperAdminInvitationRecovery.class);
        BootstrapService runner = new BootstrapService(client, bootstrap, recovery,
                false, true, "admin@example.test");
        runner.run(null);
        verify(recovery).recover("admin@example.test");
        verify(users, never()).save(any());
        verifyNoInteractions(invitations);
    }
}
