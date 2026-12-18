package com.prodetect.backend.auth;

import com.prodetect.operator.SuperAdminInvitationCommand;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(classes = SuperAdminInvitationCommand.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.neo4j.uri=bolt://localhost:7687",
                "spring.neo4j.authentication.username=test",
                "spring.neo4j.authentication.password=test",
                "spring.mail.host=localhost",
                "app.email.from=sender@example.test",
                "app.base-url=https://frontend.example.test"
        })
class SuperAdminInvitationCommandTest {
    @Autowired ApplicationContext context;
    @Autowired SuperAdminInvitationReissuer reissuer;
    @MockitoBean UserAccountRepository users;
    @MockitoBean InvitationTokenRepository tokens;
    @MockitoBean InstitutionRepository institutions;
    @MockitoBean AuditEventRepository audits;
    @MockitoBean JavaMailSender mail;
    @MockitoBean PlatformTransactionManager transactions;

    @Test
    void operatorContextUsesRealInvitationPathWithoutWebServerOrBootstrap() {
        assertFalse(context instanceof WebApplicationContext);
        assertTrue(AopUtils.isAopProxy(reissuer));
        assertFalse(context.containsBean("bootstrapService"));
        UserAccount user = invitedUser();
        InvitationToken old = new InvitationToken();
        old.setId("old");
        old.setUserId(user.getId());
        old.setExpiresAt(Instant.now().minusSeconds(1));
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.lockById(user.getId())).thenReturn(Optional.of(user));
        when(tokens.findAllByUserId(user.getId())).thenReturn(List.of(old));
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        assertEquals(user.getId(), reissuer.reissue(user.getEmail()));

        assertNotNull(old.getRevokedAt());
        verify(tokens, times(2)).save(any(InvitationToken.class));
        verify(mail).send(any(SimpleMailMessage.class));
        var event = org.mockito.ArgumentCaptor.forClass(AuditEvent.class);
        verify(audits, times(2)).save(event.capture());
        assertEquals("SUPER_ADMIN_INVITATION_REISSUED", event.getAllValues().get(1).getAction());
        assertEquals(user.getId(), event.getAllValues().get(1).getTargetUserId());
    }

    @Test
    void mailFailureRollsBackInsteadOfCommitting() {
        UserAccount user = invitedUser();
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.lockById(user.getId())).thenReturn(Optional.of(user));
        SimpleTransactionStatus status = new SimpleTransactionStatus();
        when(transactions.getTransaction(any())).thenReturn(status);
        doThrow(new MailSendException("failed")).when(mail).send(any(SimpleMailMessage.class));

        assertThrows(IllegalStateException.class, () -> reissuer.reissue(user.getEmail()));

        verify(transactions, atLeastOnce()).rollback(status);
        verify(transactions, never()).commit(any());
        verifyNoInteractions(audits);
    }

    private UserAccount invitedUser() {
        UserAccount user = new UserAccount();
        user.setId("user-1");
        user.setEmail("admin@example.test");
        user.setFirstName("Admin");
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("INVITED");
        return user;
    }
}
