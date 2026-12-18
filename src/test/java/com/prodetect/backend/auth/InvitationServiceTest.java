package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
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
        when(tokenRepository.lockByTokenHash(any()))
                .thenReturn(Optional.of(token));
        when(userRepository.lockById("user-1")).thenReturn(Optional.of(user));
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
        when(tokenRepository.lockByTokenHash(any()))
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
        when(tokenRepository.lockByTokenHash(any()))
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

    @ParameterizedTest
    @ValueSource(strings = {"PRODETECT_SUPER_ADMIN", "INSTITUTION_ADMIN", "ANALYST"})
    void activatesAllRolesWithoutChangingTheirInstitution(String role) {
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        UserAccountRepository users = mock(UserAccountRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        InvitationToken token = token("hash");
        UserAccount account = user();
        account.setRole(role);
        if ("PRODETECT_SUPER_ADMIN".equals(role)) {
            token.setInstitutionId(null);
            account.setInstitutionId(null);
        }
        when(tokens.lockByTokenHash(any())).thenReturn(Optional.of(token));
        when(users.lockById("user-1")).thenReturn(Optional.of(account));
        when(encoder.encode("new-password")).thenReturn("bcrypt");

        service(tokens, users, encoder).accept("raw-token", "new-password");

        assertEquals("ACTIVE", account.getStatus());
        assertEquals(role, account.getRole());
        assertEquals(token.getInstitutionId(), account.getInstitutionId());
        verify(tokens).save(token);
        assertEquals("bcrypt", account.getPasswordHash());
    }

    @Test
    void rejectsInvalidRevokedDeactivatedAndWeakPasswords() {
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        UserAccountRepository users = mock(UserAccountRepository.class);
        InvitationService service = service(tokens, users, mock(PasswordEncoder.class));
        assertThrows(IllegalArgumentException.class, () -> service.accept("missing", "new-password"));
        assertThrows(IllegalArgumentException.class, () -> service.accept("token", "short"));
        InvitationToken token = token("hash");
        token.setRevokedAt(Instant.now());
        when(tokens.lockByTokenHash(any())).thenReturn(Optional.of(token));
        assertThrows(IllegalArgumentException.class, () -> service.accept("token", "new-password"));
        token.setRevokedAt(null);
        UserAccount account = user();
        account.setStatus("DEACTIVATED");
        when(users.lockById("user-1")).thenReturn(Optional.of(account));
        assertThrows(IllegalArgumentException.class, () -> service.accept("token", "new-password"));
        assertNull(account.getPasswordHash());
    }

    @Test
    void rejectsSuspendedInstitution() {
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        UserAccountRepository users = mock(UserAccountRepository.class);
        InstitutionRepository institutions = mock(InstitutionRepository.class);
        Institution suspended = new Institution();
        suspended.setStatus("SUSPENDED");
        when(institutions.lockById("bank-1")).thenReturn(Optional.of(suspended));
        when(tokens.lockByTokenHash(any())).thenReturn(Optional.of(token("hash")));
        when(users.lockById("user-1")).thenReturn(Optional.of(user()));
        InvitationService service = new InvitationService(tokens, users, institutions,
                mock(EmailService.class), mock(PasswordEncoder.class), mock(AuditService.class),
                "https://frontend.example.test", 1440);
        assertThrows(IllegalArgumentException.class, () -> service.accept("token", "new-password"));
    }

    @Test
    void activatedUserCanLogInWithChosenPassword() {
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        UserAccountRepository users = mock(UserAccountRepository.class);
        InstitutionRepository institutions = mock(InstitutionRepository.class);
        UserAccount account = user();
        account.setEmail("analyst@example.test");
        Institution institution = new Institution();
        institution.setStatus("ACTIVE");
        when(tokens.lockByTokenHash(any())).thenReturn(Optional.of(token("hash")));
        when(users.lockById("user-1")).thenReturn(Optional.of(account));
        when(users.findByEmail("analyst@example.test")).thenReturn(Optional.of(account));
        when(institutions.lockById("bank-1")).thenReturn(Optional.of(institution));
        when(institutions.findById("bank-1")).thenReturn(Optional.of(institution));
        PasswordEncoder encoder = new BCryptPasswordEncoder();
        new InvitationService(tokens, users, institutions, mock(EmailService.class), encoder,
                mock(AuditService.class), "https://frontend.example.test", 1440)
                .accept("token", "new-password");

        AuthService auth = new AuthService(users, institutions, mock(SessionTokenRepository.class),
                encoder, mock(AuditService.class), 480);
        assertEquals("user-1", auth.login(
                new AuthRequests.LoginRequest("analyst@example.test", "new-password")).userId());
    }

    @Test
    void invitationSendsSharedLinkAndStoresOnlyItsHash() {
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        EmailService email = mock(EmailService.class);
        UserAccount account = user();
        account.setEmail("analyst@example.test");
        account.setFirstName("Analyst");
        InvitationService service = new InvitationService(tokens, mock(UserAccountRepository.class),
                mock(InstitutionRepository.class), email, mock(PasswordEncoder.class),
                mock(AuditService.class), "https://frontend.example.test/", 1440);
        service.createInvitation(account, "actor");

        var link = org.mockito.ArgumentCaptor.forClass(String.class);
        var stored = org.mockito.ArgumentCaptor.forClass(InvitationToken.class);
        verify(email).sendInvitation(any(), any(), link.capture());
        verify(tokens).save(stored.capture());
        String prefix = "https://frontend.example.test/activate-account?token=";
        org.junit.jupiter.api.Assertions.assertTrue(link.getValue().startsWith(prefix));
        String rawToken = link.getValue().substring(prefix.length());
        assertEquals(SecurityHash.sha256(rawToken), stored.getValue().getTokenHash());
    }

    @Test
    void failedInvitationDeliveryIsNotReportedAsSuccess() {
        EmailService email = mock(EmailService.class);
        AuditService audit = mock(AuditService.class);
        UserAccount account = user();
        account.setEmail("analyst@example.test");
        account.setFirstName("Analyst");
        doThrow(new IllegalStateException("Email delivery failed."))
                .when(email).sendInvitation(any(), any(), any());
        InvitationService service = new InvitationService(mock(InvitationTokenRepository.class),
                mock(UserAccountRepository.class), mock(InstitutionRepository.class), email,
                mock(PasswordEncoder.class), audit, "https://frontend.example.test", 1440);
        assertThrows(IllegalStateException.class, () -> service.createInvitation(account, "actor"));
        verify(audit, never()).record(any(), any(), any());
    }

    @Test
    void reissueRevokesUnusedTokensAndKeepsUsedOrRevokedTokensUnchanged() {
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        EmailService email = mock(EmailService.class);
        UserAccount account = user();
        account.setEmail("admin@example.test");
        InvitationToken expired = token("expired");
        expired.setExpiresAt(Instant.now().minusSeconds(1));
        InvitationToken used = token("used");
        used.setUsedAt(Instant.now());
        InvitationToken revoked = token("revoked");
        revoked.setRevokedAt(Instant.now());
        when(tokens.findAllByUserId("user-1")).thenReturn(List.of(expired, used, revoked));
        InvitationService service = new InvitationService(tokens, mock(UserAccountRepository.class),
                mock(InstitutionRepository.class), email, mock(PasswordEncoder.class),
                mock(AuditService.class), "https://frontend.example.test", 30);

        Instant before = Instant.now();
        service.createInvitation(account, null);

        org.junit.jupiter.api.Assertions.assertNotNull(expired.getRevokedAt());
        assertEquals("EXPIRED", expired.getStatus());
        assertNull(used.getRevokedAt());
        var saved = org.mockito.ArgumentCaptor.forClass(InvitationToken.class);
        verify(tokens, org.mockito.Mockito.times(2)).save(saved.capture());
        InvitationToken fresh = saved.getAllValues().get(1);
        assertEquals("user-1", fresh.getUserId());
        assertEquals("PENDING", fresh.getStatus());
        org.junit.jupiter.api.Assertions.assertTrue(fresh.getExpiresAt().isAfter(before.plusSeconds(29 * 60)));
        var link = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(email).sendInvitation(any(), any(), link.capture());
        String prefix = "https://frontend.example.test/activate-account?token=";
        org.junit.jupiter.api.Assertions.assertTrue(link.getValue().startsWith(prefix));
        assertEquals(SecurityHash.sha256(link.getValue().substring(prefix.length())), fresh.getTokenHash());
    }

    private InvitationService service(
            InvitationTokenRepository tokenRepository,
            UserAccountRepository userRepository,
            PasswordEncoder encoder
    ) {
        InstitutionRepository institutions = mock(InstitutionRepository.class);
        Institution institution = new Institution();
        institution.setStatus("ACTIVE");
        when(institutions.lockById("bank-1")).thenReturn(Optional.of(institution));
        return new InvitationService(
                tokenRepository,
                userRepository,
                institutions,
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
        user.setRole("ANALYST");
        return user;
    }
}