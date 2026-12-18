package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SuperAdminInvitationReissuerTest {
    private final UserAccountRepository users = mock(UserAccountRepository.class);
    private final InvitationService invitations = mock(InvitationService.class);
    private final AuditService audit = mock(AuditService.class);
    private final SuperAdminInvitationReissuer reissuer =
            new SuperAdminInvitationReissuer(users, invitations, audit);

    @Test
    void reissuesForLockedExistingSuperAdminAndAuditsTarget() {
        UserAccount user = account();
        when(users.findByEmail("admin@example.test")).thenReturn(Optional.of(user));
        when(users.lockById("user-1")).thenReturn(Optional.of(user));

        assertEquals("user-1", reissuer.reissue(" Admin@Example.test "));

        verify(invitations).createInvitation(user, null);
        verify(audit).recordForUser(null, null, "SUPER_ADMIN_INVITATION_REISSUED", "user-1");
        verify(users, never()).save(any());
    }

    @Test
    void rejectsMissingOrWrongAccountAndRechecksLockedStatus() {
        assertThrows(IllegalArgumentException.class, () -> reissuer.reissue(" "));
        assertThrows(IllegalArgumentException.class, () -> reissuer.reissue("missing@example.test"));
        UserAccount user = account();
        when(users.findByEmail("admin@example.test")).thenReturn(Optional.of(user));
        when(users.lockById("user-1")).thenReturn(Optional.of(user));
        user.setRole("ANALYST");
        assertThrows(IllegalArgumentException.class, () -> reissuer.reissue(user.getEmail()));
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setInstitutionId("bank");
        assertThrows(IllegalArgumentException.class, () -> reissuer.reissue(user.getEmail()));
        user.setInstitutionId(null);
        user.setStatus("ACTIVE");
        assertThrows(IllegalArgumentException.class, () -> reissuer.reissue(user.getEmail()));
        user.setStatus("DEACTIVATED");
        assertThrows(IllegalArgumentException.class, () -> reissuer.reissue(user.getEmail()));
        verifyNoInteractions(invitations, audit);
        verify(users, never()).save(any());
    }

    @Test
    void deliveryFailureRollsBackOperatorTransaction() {
        UserAccount user = account();
        when(users.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(users.lockById(user.getId())).thenReturn(Optional.of(user));
        doThrow(new IllegalStateException("Email delivery failed."))
                .when(invitations).createInvitation(user, null);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        SimpleTransactionStatus status = new SimpleTransactionStatus();
        when(transactions.getTransaction(any())).thenReturn(status);
        ProxyFactory proxy = new ProxyFactory(reissuer);
        proxy.addAdvice(new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
        SuperAdminInvitationReissuer transactional = (SuperAdminInvitationReissuer) proxy.getProxy();

        assertThrows(IllegalStateException.class, () -> transactional.reissue(user.getEmail()));

        verify(transactions).rollback(status);
        verify(transactions, never()).commit(any());
        verifyNoInteractions(audit);
    }

    private UserAccount account() {
        UserAccount user = new UserAccount();
        user.setId("user-1");
        user.setEmail("admin@example.test");
        user.setRole("PRODETECT_SUPER_ADMIN");
        user.setStatus("INVITED");
        return user;
    }
}
