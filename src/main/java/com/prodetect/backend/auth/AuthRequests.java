package com.prodetect.backend.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import java.time.Instant;

public final class AuthRequests {

    private AuthRequests() {}

    public record LoginRequest(
            @NotBlank @Email String email,
            @NotBlank String password
    ) {}

    public record InvitationAcceptRequest(
            @NotBlank String token,
            @NotBlank String password
    ) {}

    public record PasswordResetRequest(
            @NotBlank @Email String email
    ) {}

    public record PasswordResetConfirmRequest(
            @NotBlank String token,
            @NotBlank String password
    ) {}

    public record InstitutionRequest(
            @NotBlank String name,
            @NotBlank String institutionType,
            @NotBlank String country,
            @NotBlank @Email String officialEmail,
            @NotBlank String contactPerson,
            @NotBlank String status
    ) {}

    public record InstitutionAdminRequest(
            @NotBlank String firstName,
            @NotBlank String lastName,
            @NotBlank @Email String email,
            String phone
    ) {}

    public record InviteUserRequest(
            @NotBlank String firstName,
            @NotBlank String lastName,
            @NotBlank @Email String email,
            String phone,
            @NotBlank String role
    ) {}

    public record StatusRequest(
            @NotBlank String status
    ) {}

    public record ApiKeyRequest(
            @NotBlank String name
    ) {}

    public record AuthResponse(
            String accessToken,
            String tokenType,
            long expiresIn,
            String userId,
            String role,
            String institutionId
    ) {}

    public record ApiKeyResponse(
            String id,
            String name,
            String key,
            String keyPrefix,
            String status
    ) {}

    public record ApiKeySummary(
            String id,
            String name,
            String keyPrefix,
            String status,
            Instant createdAt,
            Instant lastUsedAt
    ) {}

    public record UserResponse(
            String id,
            String institutionId,
            String firstName,
            String lastName,
            String email,
            String phone,
            String role,
            String status,
            Instant invitedAt,
            Instant activatedAt,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public static UserResponse userResponse(UserAccount user) {
        return new UserResponse(
                user.getId(),
                user.getInstitutionId(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getPhone(),
                user.getRole(),
                user.getStatus(),
                user.getInvitedAt(),
                user.getActivatedAt(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }

    public static ApiKeySummary apiKeySummary(ApiKey key) {
        return new ApiKeySummary(
                key.getId(),
                key.getName(),
                key.getKeyPrefix(),
                key.getStatus(),
                key.getCreatedAt(),
                key.getLastUsedAt()
        );
    }
}
