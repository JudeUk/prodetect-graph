package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UserServiceTest {

    @Test
    void institutionAdminCanInviteAnalyst() {
        UserAccountRepository repository =
                mock(UserAccountRepository.class);
        InstitutionRepository institutionRepository =
                mock(InstitutionRepository.class);
        InvitationService invitationService =
                mock(InvitationService.class);
        Institution institution = new Institution();
        institution.setStatus("ACTIVE");
        when(institutionRepository.findById("bank-1"))
                .thenReturn(Optional.of(institution));
        when(repository.findByInstitutionIdAndEmail(
                "bank-1", "analyst@bank.test"
        )).thenReturn(Optional.empty());
        when(repository.save(any(UserAccount.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        UserService service = new UserService(
                repository,
                institutionRepository,
                invitationService,
                mock(AuditService.class)
        );
        UserAccount invited = service.invite(
                "bank-1",
                new AuthRequests.InviteUserRequest(
                        "Jane",
                        "Doe",
                        "analyst@bank.test",
                        null,
                        "ANALYST"
                ),
                "admin-1"
        );

        assertEquals("ANALYST", invited.getRole());
        assertEquals("INVITED", invited.getStatus());
        assertEquals("bank-1", invited.getInstitutionId());
    }

    @Test
    void rejectsSuperAdminInvitationRole() {
        UserService service = new UserService(
                mock(UserAccountRepository.class),
                mock(InstitutionRepository.class),
                mock(InvitationService.class),
                mock(AuditService.class)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.invite(
                        "bank-1",
                        new AuthRequests.InviteUserRequest(
                                "Jane",
                                "Doe",
                                "admin@bank.test",
                                null,
                                "PRODETECT_SUPER_ADMIN"
                        ),
                        "admin-1"
                )
        );
    }
}