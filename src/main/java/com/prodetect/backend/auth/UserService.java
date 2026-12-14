package com.prodetect.backend.auth;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class UserService {

    private static final Set<String> INVITABLE_ROLES =
            Set.of("INSTITUTION_ADMIN", "ANALYST");

    private final UserAccountRepository repository;
    private final InstitutionRepository institutionRepository;
    private final InvitationService invitationService;
    private final AuditService auditService;

    public UserService(
            UserAccountRepository repository,
            InstitutionRepository institutionRepository,
            InvitationService invitationService,
            AuditService auditService
    ) {
        this.repository = repository;
        this.institutionRepository = institutionRepository;
        this.invitationService = invitationService;
        this.auditService = auditService;
    }

    @Transactional
    public UserAccount invite(
            String institutionId,
            AuthRequests.InviteUserRequest request,
            String actorUserId
    ) {
        if (!INVITABLE_ROLES.contains(request.role())) {
            throw new IllegalArgumentException(
                    "Invitation role must be INSTITUTION_ADMIN or ANALYST."
            );
        }
        validateInstitution(institutionId);
        String email = normalizeEmail(request.email());
        if (repository.findByInstitutionIdAndEmail(institutionId, email)
                .isPresent()) {
            throw new IllegalArgumentException(
                    "A user with this email already exists in the institution."
            );
        }

        UserAccount user = createUser(
                institutionId,
                request.firstName(),
                request.lastName(),
                email,
                request.phone(),
                request.role()
        );
        invitationService.createInvitation(user, actorUserId);
        auditService.record(
                actorUserId,
                institutionId,
                "FIRST_INSTITUTION_ADMIN_CREATED"
        );
        return user;
    }

    @Transactional
    public UserAccount createFirstInstitutionAdmin(
            String institutionId,
            AuthRequests.InstitutionAdminRequest request,
            String actorUserId
    ) {
        validateInstitution(institutionId);
        String email = normalizeEmail(request.email());
        if (repository.findByInstitutionIdAndEmail(institutionId, email)
                .isPresent()) {
            throw new IllegalArgumentException(
                    "A user with this email already exists in the institution."
            );
        }
        UserAccount user = createUser(
                institutionId,
                request.firstName(),
                request.lastName(),
                email,
                request.phone(),
                "INSTITUTION_ADMIN"
        );
        invitationService.createInvitation(user, actorUserId);
        return user;
    }

    @Transactional(readOnly = true)
    public List<UserAccount> list(String institutionId) {
        return repository.findAllByInstitutionId(institutionId);
    }

    @Transactional
    public UserAccount setStatus(
            String institutionId,
            String userId,
            String status,
            String actorUserId
    ) {
        if (!Set.of("ACTIVE", "DEACTIVATED").contains(status)) {
            throw new IllegalArgumentException(
                    "User status must be ACTIVE or DEACTIVATED."
            );
        }
        UserAccount user = repository.lockById(userId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "User not found."
                ));
        if (!institutionId.equals(user.getInstitutionId())) {
            throw new IllegalArgumentException("User access denied.");
        }
        if ("PRODETECT_SUPER_ADMIN".equals(user.getRole())) {
            throw new IllegalArgumentException(
                    "Super Admin users cannot be managed here."
            );
        }
        if ("ACTIVE".equals(status) && user.getPasswordHash() == null) {
            throw new IllegalArgumentException(
                    "An invited user must accept their invitation before activation."
            );
        }
        Instant now = Instant.now();
        user.setStatus(status);
        user.setUpdatedAt(now);
        repository.save(user);
        auditService.record(
                actorUserId,
                institutionId,
                "USER_STATUS_" + status
        );
        return user;
    }

    @Transactional
    public void resendInvitation(
            String institutionId,
            String userId,
            String actorUserId
    ) {
        UserAccount user = findInstitutionUser(institutionId, userId);
        if (!"INVITED".equals(user.getStatus())) {
            throw new IllegalArgumentException(
                    "Only invited users can receive a new invitation."
            );
        }
        invitationService.createInvitation(user, actorUserId);
    }

    @Transactional
    public void revokeInvitation(
            String institutionId,
            String userId,
            String actorUserId
    ) {
        findInstitutionUser(institutionId, userId);
        invitationService.revoke(userId, actorUserId);
    }

    private UserAccount createUser(
            String institutionId,
            String firstName,
            String lastName,
            String email,
            String phone,
            String role
    ) {
        Instant now = Instant.now();
        UserAccount user = new UserAccount();
        user.setId(UUID.randomUUID().toString());
        user.setInstitutionId(institutionId);
        user.setFirstName(firstName.trim());
        user.setLastName(lastName.trim());
        user.setEmail(email);
        user.setPhone(phone == null ? null : phone.trim());
        user.setRole(role);
        user.setStatus("INVITED");
        user.setInvitedAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);
        return repository.save(user);
    }

    private UserAccount findInstitutionUser(
            String institutionId,
            String userId
    ) {
        UserAccount user = repository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "User not found."
                ));
        if (!institutionId.equals(user.getInstitutionId())) {
            throw new IllegalArgumentException("User access denied.");
        }
        return user;
    }

    private void validateInstitution(String institutionId) {
        Institution institution = institutionRepository.findById(institutionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Institution not found."
                ));
        if (!"ACTIVE".equals(institution.getStatus())
                && !"PENDING".equals(institution.getStatus())) {
            throw new IllegalArgumentException(
                    "Institution is not available for user creation."
            );
        }
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase();
    }
}
