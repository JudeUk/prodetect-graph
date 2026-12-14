package com.prodetect.backend.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    public List<AuthRequests.UserResponse> list() {
        AuthenticatedIdentity identity = InstitutionAccess.currentIdentity();
        InstitutionAccess.requireInstitution(identity.institutionId());
        return userService.list(identity.institutionId()).stream()
                .map(AuthRequests::userResponse)
                .toList();
    }

    @PostMapping("/invitations")
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthRequests.UserResponse invite(
            @Valid @RequestBody AuthRequests.InviteUserRequest request
    ) {
        AuthenticatedIdentity identity = InstitutionAccess.currentIdentity();
        InstitutionAccess.requireInstitution(identity.institutionId());
        return AuthRequests.userResponse(
                userService.invite(
                        identity.institutionId(),
                        request,
                        identity.userId()
                )
        );
    }

    @PatchMapping("/{userId}/status")
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    public AuthRequests.UserResponse setStatus(
            @PathVariable String userId,
            @Valid @RequestBody AuthRequests.StatusRequest request
    ) {
        AuthenticatedIdentity identity = InstitutionAccess.currentIdentity();
        InstitutionAccess.requireInstitution(identity.institutionId());
        return AuthRequests.userResponse(
                userService.setStatus(
                        identity.institutionId(),
                        userId,
                        request.status(),
                        identity.userId()
                )
        );
    }

    @PostMapping("/{userId}/invitation/resend")
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resendInvitation(@PathVariable String userId) {
        AuthenticatedIdentity identity = InstitutionAccess.currentIdentity();
        InstitutionAccess.requireInstitution(identity.institutionId());
        userService.resendInvitation(
                identity.institutionId(),
                userId,
                identity.userId()
        );
    }

    @DeleteMapping("/{userId}/invitation")
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeInvitation(@PathVariable String userId) {
        AuthenticatedIdentity identity = InstitutionAccess.currentIdentity();
        InstitutionAccess.requireInstitution(identity.institutionId());
        userService.revokeInvitation(
                identity.institutionId(),
                userId,
                identity.userId()
        );
    }
}