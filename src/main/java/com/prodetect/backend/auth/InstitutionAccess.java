package com.prodetect.backend.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class InstitutionAccess {

    private InstitutionAccess() {}

    public static String requireInstitution(String requestedInstitutionId) {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedIdentity identity)) {
            throw new IllegalStateException("Authentication required.");
        }
        if (!identity.role().equals("API_KEY")
                && !identity.role().equals("INSTITUTION_ADMIN")
                && !identity.role().equals("ANALYST")) {
            throw new IllegalStateException(
                    "This identity cannot access institution operational data."
            );
        }
        if (identity.institutionId() == null
                || !identity.institutionId().equals(requestedInstitutionId)) {
            throw new IllegalArgumentException(
                    "Institution access denied."
            );
        }
        return identity.institutionId();
    }

    public static AuthenticatedIdentity currentIdentity() {
        Authentication authentication =
                SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !(authentication.getPrincipal() instanceof AuthenticatedIdentity identity)) {
            throw new IllegalStateException("Authentication required.");
        }
        return identity;
    }
}
