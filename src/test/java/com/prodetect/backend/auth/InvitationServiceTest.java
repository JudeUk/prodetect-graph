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

class InvitationServiceTest {

    @Test
    void acceptsInvitationOnceAndActivatesUser() {
        InvitationTokenRepository tokenRepository =
                mock(InvitationTokenRepository.class);
        UserAccountRepository userRepository =
                mock(UserAccountRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        InvitationToken token = token("token-hash");
        UserAccount user = user();
        when(tokenRepository.findByTokenHash(any()))
                .thenReturn(Optional.of(token));
        when(userRepository.findById("user-1")).thenReturn(Optional.of(user));
        when(encoder.encode("new-password")).thenReturn("bcrypt");
        when(userRepository.save(any())).thenAnswer(invocation ->
                invocation.getArgument(0));

        InvitationService service = service(
                tokenRepository,
                userRepository,
                encoder
        );
        UserAccount accepted = service.accept("raw-token", "new-password");

        assertEquals("ACTIVE", accepted.getStatus());
        assertEquals("bcrypt", accepted.getPasswordHash());
        assertEquals("token-hash", token.getTokenHash());
    }

    @Test
    void rejectsExpiredInvitation() {
        InvitationTokenRepository tokenRepository =
                mock(InvitationTokenRepository.class);
        InvitationToken token = token("token-hash");
        token.setExpiresAt(Instant.now().minusSeconds(1));
        when(tokenRepository.findByTokenHash(any()))
                .thenReturn(Optional.of(token));

        InvitationService service = service(
                tokenRepository,
                mock(UserAccountRepository.class),
                mock(PasswordEncoder.class)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.accept("raw-token", "new-password")
        );
    }

    @Test
    void rejectsReusedInvitation() {
        InvitationTokenRepository tokenRepository =
                mock(InvitationTokenRepository.class);
        InvitationToken token = token("token-hash");
        token.setUsedAt(Instant.now());
        when(tokenRepository.findByTokenHash(any()))
                .thenReturn(Optional.of(token));

        InvitationService service = service(
                tokenRepository,
                mock(UserAccountRepository.class),
                mock(PasswordEncoder.class)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.accept("raw-token", "new-password")
        );
    }

    private InvitationService service(
            InvitationTokenRepository tokenRepository,
            UserAccountRepository userRepository,
            PasswordEncoder encoder
    ) {
        return new InvitationService(
                tokenRepository,
                userRepository,
                mock(EmailService.class),
                encoder,
                mock(AuditService.class),
                "http://localhost/activate",
                1440
        );
    }

    private InvitationToken token(String hash) {
        InvitationToken token = new InvitationToken();
        token.setTokenHash(hash);
        token.setUserId("user-1");
        token.setInstitutionId("bank-1");
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        return token;
    }

    private UserAccount user() {
        UserAccount user = new UserAccount();
        user.setId("user-1");
        user.setInstitutionId("bank-1");
        user.setStatus("INVITED");
        return user;
    }
}