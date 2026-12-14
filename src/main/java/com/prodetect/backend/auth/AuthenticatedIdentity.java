package com.prodetect.backend.auth;

public record AuthenticatedIdentity(
        String userId,
        String institutionId,
        String role,
        String accountStatus
) {}