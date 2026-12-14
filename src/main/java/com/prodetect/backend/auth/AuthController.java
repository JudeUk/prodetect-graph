package com.prodetect.backend.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final InvitationService invitationService;
    private final PasswordResetService passwordResetService;

    public AuthController(
            AuthService authService,
            InvitationService invitationService,
            PasswordResetService passwordResetService
    ) {
        this.authService = authService;
        this.invitationService = invitationService;
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/login")
    public AuthRequests.AuthResponse login(
            @Valid @RequestBody AuthRequests.LoginRequest request
    ) {
        return authService.login(request);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader("Authorization") String authorization) {
        authService.logout(bearerToken(authorization));
    }

    @PostMapping({"/activate-account", "/invitations/accept"})
    public AuthRequests.UserResponse acceptInvitation(
            @Valid @RequestBody AuthRequests.InvitationAcceptRequest request
    ) {
        return AuthRequests.userResponse(
                invitationService.accept(request.token(), request.password())
        );
    }

    @PostMapping("/password-reset/request")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestPasswordReset(
            @Valid @RequestBody AuthRequests.PasswordResetRequest request
    ) {
        passwordResetService.request(request.email());
    }

    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmPasswordReset(
            @Valid @RequestBody AuthRequests.PasswordResetConfirmRequest request
    ) {
        passwordResetService.confirm(request.token(), request.password());
    }

    private String bearerToken(String authorization) {
        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new IllegalArgumentException(
                    "A Bearer authorization header is required."
            );
        }
        return authorization.substring("Bearer ".length()).trim();
    }
}