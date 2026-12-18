package com.prodetect.backend.auth;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RecoveryDiagnosticsTest {
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final List<Logger> loggers = new ArrayList<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        for (Class<?> type : List.of(BootstrapService.class, SuperAdminInvitationRecovery.class,
                InvitationRecoveryAttemptService.class, InvitationService.class, SmtpEmailService.class)) {
            Logger logger = (Logger) LoggerFactory.getLogger(type);
            logger.addAppender(logs);
            loggers.add(logger);
        }
    }

    @AfterEach
    void stopCapture() {
        loggers.forEach(logger -> logger.detachAppender(logs));
        logs.stop();
    }

    @Test
    void startupLogsFlagsAndRecoveryInvocationWithoutEmail() {
        Neo4jClient neo4j = mock(Neo4jClient.class, RETURNS_DEEP_STUBS);
        SuperAdminInvitationRecovery recovery = mock(SuperAdminInvitationRecovery.class);
        BootstrapService startup = new BootstrapService(neo4j, mock(SuperAdminBootstrap.class),
                recovery, false, true, "sensitive@example.test");

        startup.run(null);

        verify(recovery).recover("sensitive@example.test");
        assertLog("bootstrapEnabled=false, recoveryEnabled=true");
        assertLog("Bootstrap skipped: SUPER_ADMIN_BOOTSTRAP_ENABLED is false");
        assertLog("Recovery invoked");
        assertFalse(allLogs().contains("sensitive@example.test"));
        logs.list.clear();
        new BootstrapService(neo4j, mock(SuperAdminBootstrap.class), recovery, false, false, "").run(null);
        assertLog("Recovery skipped: SUPER_ADMIN_INVITATION_RECOVERY_ENABLED is false");
    }

    @Test
    void recoveryLogsClassificationSkipsAndCooldown() {
        Neo4jClient neo4j = mock(Neo4jClient.class, RETURNS_DEEP_STUBS);
        UserAccountRepository users = mock(UserAccountRepository.class);
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        InvitationRecoveryAttemptService attempts = mock(InvitationRecoveryAttemptService.class);
        InvitationService invitations = mock(InvitationService.class);
        UserAccount user = new UserAccount();
        user.setId("user");
        user.setEmail("private@example.test");
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("INVITED");
        when(users.existsByRole("PRODETECT_SUPER_ADMIN")).thenReturn(true);
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.lockById(user.getId())).thenReturn(Optional.of(user));
        SuperAdminInvitationRecovery recovery = new SuperAdminInvitationRecovery(neo4j, users, tokens, attempts,
                invitations, mock(AuditService.class), Validation.buildDefaultValidatorFactory().getValidator());
        InvitationToken token = new InvitationToken();
        token.setId("bc104a41-9568-4c72-83fc-a33932942e66");
        token.setStatus("PENDING");
        token.setTokenHash("private-token-hash");
        token.setCreatedAt(Instant.now().minusSeconds(3600));
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(token));

        recovery.recover(user.getEmail());

        assertLog("Bootstrap lock acquired");
        assertLog("Recovery transaction completion unavailable");
        assertLog("classification=VALID");
        assertLog("validFound=true");
        assertLog("Recovery skipped: a valid unused invitation exists");
        verifyNoInteractions(attempts, invitations);

        logs.list.clear();
        token.setExpiresAt(Instant.now().minusSeconds(1));
        when(attempts.isCoolingDown(any(), any())).thenReturn(true);
        recovery.recover(user.getEmail());
        assertLog("classification=EXPIRED");
        assertLog("Recovery deferred: cooldown is active");
        verify(attempts, never()).record(any(), any());

        logs.list.clear();
        user.setStatus("ACTIVE");
        recovery.recover(user.getEmail());
        assertLog("Recovery skipped: account is not INVITED");
        when(users.existsByRole("PRODETECT_SUPER_ADMIN")).thenReturn(false);
        recovery.recover(user.getEmail());
        assertLog("Recovery skipped: no Super Admin exists");
        assertFalse(allLogs().contains("private@example.test"));
        assertFalse(allLogs().contains("private-token-hash"));
    }

    @Test
    void recoveryLogsReplacementStagesInOrder() {
        Neo4jClient neo4j = mock(Neo4jClient.class, RETURNS_DEEP_STUBS);
        UserAccountRepository users = mock(UserAccountRepository.class);
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        InvitationRecoveryAttemptService attempts = mock(InvitationRecoveryAttemptService.class);
        InvitationService invitations = mock(InvitationService.class);
        AuditService audit = mock(AuditService.class);
        UserAccount user = new UserAccount();
        user.setId("user");
        user.setEmail("private@example.test");
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("INVITED");
        when(users.existsByRole("PRODETECT_SUPER_ADMIN")).thenReturn(true);
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.lockById(user.getId())).thenReturn(Optional.of(user));
        InvitationToken token = new InvitationToken();
        token.setStatus("REVOKED");
        token.setCreatedAt(Instant.now().minusSeconds(3600));
        token.setExpiresAt(Instant.now().plusSeconds(3600));
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(token));
        SuperAdminInvitationRecovery recovery = new SuperAdminInvitationRecovery(neo4j, users, tokens, attempts,
                invitations, audit, Validation.buildDefaultValidatorFactory().getValidator());

        recovery.recover(user.getEmail());

        assertLog("classification=REVOKED");
        assertLog("validFound=false");
        assertLog("Recovery attempt recording completed");
        assertLog("Replacement invitation creation started");
        assertLog("Replacement invitation creation completed");
        assertLog("Recovery audit event recorded");
        assertLog("Recovery method completed");
        String output = allLogs();
        assertTrue(output.indexOf("Recovery attempt recording completed")
                < output.indexOf("Replacement invitation creation started"));
        assertTrue(output.indexOf("Replacement invitation creation completed")
                < output.indexOf("Recovery audit event recorded"));
        verify(invitations).createInvitation(user, null);
    }

    @Test
    void transactionOutcomesAreLoggedOnlyAfterCompletion() {
        TransactionTemplate transaction = new TransactionTemplate(new TestTransactionManager());
        InvitationRecoveryAttemptService attempts = new InvitationRecoveryAttemptService(
                mock(InvitationRecoveryAttemptRepository.class), 15);
        InvitationTokenRepository tokens = mock(InvitationTokenRepository.class);
        EmailService email = mock(EmailService.class);
        InvitationService invitations = new InvitationService(tokens, mock(UserAccountRepository.class),
                mock(InstitutionRepository.class), email, mock(PasswordEncoder.class), mock(AuditService.class),
                "https://frontend.example.test", 1440);
        UserAccount user = new UserAccount();
        user.setId("user");
        user.setEmail("private@example.test");
        user.setRole("PRODETECT_SUPER_ADMIN");

        assertFalse(attempts.isCoolingDown(null, Instant.now()));
        assertLog("durationMinutes=15");
        transaction.executeWithoutResult(status -> {
            attempts.record(user.getId(), Instant.now());
            assertLog("Recovery attempt saved; transaction completion pending");
            assertNoLog("Recovery attempt transaction committed");
        });
        assertLog("Recovery attempt transaction committed");

        logs.list.clear();
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            attempts.record(user.getId(), Instant.now());
            throw new IllegalStateException("simulated failure");
        }));
        assertLog("Recovery attempt transaction rolled back");
        assertNoLog("Recovery attempt transaction committed");

        logs.list.clear();
        transaction.executeWithoutResult(status -> {
            invitations.createInvitation(user, null);
            assertLog("Previous invitations reloaded: count=0");
            assertLog("New invitation record saved");
            assertLog("EmailService.sendInvitation returned successfully");
            assertNoLog("Invitation transaction committed");
        });
        assertLog("Invitation transaction committed");

        logs.list.clear();
        doThrow(new IllegalStateException("private-token-and-recipient"))
                .when(email).sendInvitation(any(), any(), any());
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status ->
                invitations.createInvitation(user, null)));
        assertLog("Invitation creation failed");
        assertLog("Invitation transaction rolled back");
        assertNoLog("Invitation transaction committed");
        assertNoLog("EmailService.sendInvitation returned successfully");
        assertFalse(allLogs().contains("private-token-and-recipient"));
    }

    @Test
    void smtpFailureRetainsNestedStackFramesButRedactsEveryMessage() {
        JavaMailSender sender = mock(JavaMailSender.class);
        String secret = "private-token-and-recipient";
        RuntimeException cause = new IllegalArgumentException(secret);
        cause.addSuppressed(new IllegalStateException(secret));
        jakarta.mail.MessagingException nested = new jakarta.mail.MessagingException(secret,
                new java.io.IOException(secret));
        doThrow(new MailSendException(secret, cause, Map.of(new SimpleMailMessage(), nested)))
                .when(sender).send(any(SimpleMailMessage.class));
        SmtpEmailService smtp = new SmtpEmailService(sender, "private@example.test",
                "smtp.hostinger.com", "465", "true", "false");

        assertThrows(IllegalStateException.class, () -> smtp.sendInvitation("private@example.test", "Name", secret));

        assertLog("host=smtp.hostinger.com, port=465, ssl=true, starttls=false");
        assertLog("Calling JavaMailSender.send");
        assertLog("SMTP delivery failed");
        assertNoLog("JavaMailSender.send returned successfully");
        String output = allLogs();
        assertTrue(output.contains("java.lang.IllegalArgumentException"));
        assertTrue(output.contains("java.lang.IllegalStateException"));
        assertTrue(output.contains("jakarta.mail.MessagingException"));
        assertTrue(output.contains("java.io.IOException"));
        assertTrue(output.contains("RecoveryDiagnosticsTest"));
        assertFalse(output.contains(secret));
        assertFalse(output.contains("private@example.test"));
    }

    @Test
    void smtpSuccessLogsSubmissionAndDoesNotExposeMalformedHost() {
        JavaMailSender sender = mock(JavaMailSender.class);
        SmtpEmailService smtp = new SmtpEmailService(sender, "private@example.test",
                "password@host.example", "465", "true", "false");
        smtp.sendInvitation("private@example.test", "Name", "secret-link");
        assertLog("host=<invalid>");
        assertLog("JavaMailSender.send returned successfully");
        assertFalse(allLogs().contains("password@host.example"));
        assertFalse(allLogs().contains("secret-link"));
    }

    private void assertLog(String expected) {
        assertTrue(allLogs().contains(expected), () -> "Missing log: " + expected);
    }

    private void assertNoLog(String expected) {
        assertFalse(allLogs().contains(expected), () -> "Unexpected log: " + expected);
    }

    private String allLogs() {
        StringBuilder result = new StringBuilder();
        for (ILoggingEvent event : logs.list) {
            result.append(event.getFormattedMessage()).append('\n');
            if (event.getThrowableProxy() != null) {
                result.append(ThrowableProxyUtil.asString(event.getThrowableProxy()));
            }
        }
        return result.toString();
    }

    private static class TestTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {}

        @Override
        protected void doCommit(DefaultTransactionStatus status) {}

        @Override
        protected void doRollback(DefaultTransactionStatus status) {}
    }
}
