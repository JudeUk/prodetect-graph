package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    @Test
    void loginReturnsTrustedInstitutionRoleAndSessionToken() {
        UserAccountRepository userRepository =
                mock(UserAccountRepository.class);
        InstitutionRepository institutionRepository =
                mock(InstitutionRepository.class);
        SessionTokenRepository sessionRepository =
                mock(SessionTokenRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AuditService auditService = mock(AuditService.class);

        UserAccount user = user("user-1", "bank-1", "ANALYST", "ACTIVE");
        user.setPasswordHash("bcrypt");
        Institution institution = institution("bank-1", "ACTIVE");
        when(userRepository.findByEmail("analyst@bank.test"))
                .thenReturn(Optional.of(user));
        when(institutionRepository.findById("bank-1"))
                .thenReturn(Optional.of(institution));
        when(encoder.matches("password", "bcrypt")).thenReturn(true);
        when(sessionRepository.save(any(SessionToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        AuthService service = new AuthService(
                userRepository,
                institutionRepository,
                sessionRepository,
                encoder,
                auditService,
                480
        );
        AuthRequests.AuthResponse response = service.login(
                new AuthRequests.LoginRequest(
                        "analyst@bank.test",
                        "password"
                )
        );

        assertEquals("user-1", response.userId());
        assertEquals("ANALYST", response.role());
        assertEquals("bank-1", response.institutionId());
        assertEquals("Bearer", response.tokenType());
    }

    @Test
    void loginRejectsDeactivatedUsers() {
        UserAccountRepository userRepository =
                mock(UserAccountRepository.class);
        UserAccount user = user("user-1", "bank-1", "ANALYST", "DEACTIVATED");
        user.setPasswordHash("bcrypt");
        when(userRepository.findByEmail(anyString()))
                .thenReturn(Optional.of(user));
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.matches("password", "bcrypt")).thenReturn(true);

        AuthService service = new AuthService(
                userRepository,
                mock(InstitutionRepository.class),
                mock(SessionTokenRepository.class),
                encoder,
                mock(AuditService.class),
                480
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.login(new AuthRequests.LoginRequest(
                        "analyst@bank.test",
                        "password"
                ))
        );
    }

    private UserAccount user(
            String id,
            String institutionId,
            String role,
            String status
    ) {
        UserAccount user = new UserAccount();
        user.setId(id);
        user.setInstitutionId(institutionId);
        user.setEmail("analyst@bank.test");
        user.setRole(role);
        user.setStatus(status);
        return user;
    }

    private Institution institution(String id, String status) {
        Institution institution = new Institution();
        institution.setId(id);
        institution.setStatus(status);
        return institution;
    }
}