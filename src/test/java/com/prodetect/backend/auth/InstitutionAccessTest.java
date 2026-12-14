package com.prodetect.backend.auth;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InstitutionAccessTest {

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void allowsOnlyMatchingInstitution() {
        authenticate("bank-1", "ANALYST");

        assertEquals("bank-1",
                InstitutionAccess.requireInstitution("bank-1"));
        assertThrows(
                IllegalArgumentException.class,
                () -> InstitutionAccess.requireInstitution("bank-2")
        );
    }

    @Test
    void deniesSuperAdminAsOperationalInstitutionIdentity() {
        authenticate(null, "PRODETECT_SUPER_ADMIN");

        assertThrows(
                IllegalStateException.class,
                () -> InstitutionAccess.requireInstitution("bank-1")
        );
    }

    private void authenticate(String institutionId, String role) {
        AuthenticatedIdentity identity = new AuthenticatedIdentity(
                "user-1",
                institutionId,
                role,
                "ACTIVE"
        );
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        identity,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + role))
                )
        );
    }
}