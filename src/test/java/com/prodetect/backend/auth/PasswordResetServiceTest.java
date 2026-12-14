package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PasswordResetServiceTest {

    @Test
    void confirmsPasswordResetOnce() {
        PasswordResetTokenRepository tokenRepository =
                mock(PasswordResetTokenRepository.class);
        UserAccountRepository userRepository =
                mock(UserAccountRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        PasswordResetToken token = new PasswordResetToken();
        token.setUserId("user-1");
        token.setInstitutionId("bank-1");
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        UserAccount user = new UserAccount();
        user.setId("user-1");
        user.setInstitutionId("bank-1");
        when(tokenRepository.findByTokenHash(any()))
                .thenReturn(Optional.of(token));
        when(userRepository.findById("user-1"))
                .thenReturn(Optional.of(user));
        when(encoder.encode("new-password")).thenReturn("bcrypt");
        when(userRepository.save(any())).thenAnswer(invocation ->
                invocation.getArgument(0));

        PasswordResetService service = new PasswordResetService(
                tokenRepository,
                userRepository,
                mock(EmailService.class),
                encoder,
                mock(AuditService.class),
                "http://localhost/reset",
                30
        );
        service.confirm("raw-token", "new-password");

        assertEquals("bcrypt", user.getPasswordHash());
        assertEquals(true, token.getUsedAt() != null);
    }

    @Test
    void rejectsExpiredPasswordReset() {
        PasswordResetTokenRepository tokenRepository =
                mock(PasswordResetTokenRepository.class);
        PasswordResetToken token = new PasswordResetToken();
        token.setExpiresAt(Instant.now().minusSeconds(1));
        when(tokenRepository.findByTokenHash(any()))
                .thenReturn(Optional.of(token));

        PasswordResetService service = new PasswordResetService(
                tokenRepository,
                mock(UserAccountRepository.class),
                mock(EmailService.class),
                mock(PasswordEncoder.class),
                mock(AuditService.class),
                "http://localhost/reset",
                30
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.confirm("raw-token", "new-password")
        );
    }
}