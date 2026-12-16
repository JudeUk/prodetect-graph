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
import static org.mockito.Mockito.verify;

class PasswordResetServiceTest {

    @Test
    void requestSendsResetEmailForActiveUser() {
        UserAccountRepository users = mock(UserAccountRepository.class);
        PasswordResetTokenRepository tokens = mock(PasswordResetTokenRepository.class);
        EmailService email = mock(EmailService.class);
        UserAccount user = new UserAccount();
        user.setId("user-1");
        user.setEmail("admin@example.test");
        user.setFirstName("Admin");
        user.setStatus("ACTIVE");
        user.setInstitutionId("bank-1");
        when(users.findByEmail("admin@example.test")).thenReturn(Optional.of(user));

        PasswordResetService service = new PasswordResetService(
                tokens,
                users,
                email,
                mock(PasswordEncoder.class),
                mock(AuditService.class),
                "https://prodetect.live/reset-password",
                30
        );
        service.request("admin@example.test");

        var link = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(email).sendPasswordReset(
                org.mockito.ArgumentMatchers.eq("admin@example.test"),
                org.mockito.ArgumentMatchers.eq("Admin"),
                link.capture()
        );
        org.junit.jupiter.api.Assertions.assertTrue(
                link.getValue().startsWith("https://prodetect.live/reset-password?token="));
        var savedToken = org.mockito.ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokens).save(savedToken.capture());
        org.junit.jupiter.api.Assertions.assertEquals(
                SecurityHash.sha256(link.getValue().substring(link.getValue().indexOf("token=") + 6)),
                savedToken.getValue().getTokenHash());
    }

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