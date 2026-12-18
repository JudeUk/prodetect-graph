package com.prodetect.backend.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Objects;

@Service
public class SuperAdminInvitationReissuer {

    private final UserAccountRepository users;
    private final InvitationService invitations;
    private final AuditService audit;

    public SuperAdminInvitationReissuer(UserAccountRepository users,
                                       InvitationService invitations,
                                       AuditService audit) {
        this.users = users;
        this.invitations = invitations;
        this.audit = audit;
    }

    @Transactional
    public String reissue(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("SUPER_ADMIN_EMAIL is required.");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        UserAccount found = users.findByEmail(normalized)
                .orElseThrow(() -> new IllegalArgumentException("Super Admin account not found."));
        // Lock the account before checking its current status or replacing invitations.
        UserAccount user = users.lockById(found.getId())
                .orElseThrow(() -> new IllegalArgumentException("Super Admin account not found."));
        if (!Objects.equals(normalized, user.getEmail())
                || !"PRODETECT_SUPER_ADMIN".equals(user.getRole())
                || user.getInstitutionId() != null) {
            throw new IllegalArgumentException("Account is not a valid Super Admin.");
        }
        if (!"INVITED".equals(user.getStatus())) {
            throw new IllegalArgumentException("Only invited Super Admins can receive a new invitation.");
        }
        invitations.createInvitation(user, null);
        audit.recordForUser(null, null, "SUPER_ADMIN_INVITATION_REISSUED", user.getId());
        return user.getId();
    }
}
