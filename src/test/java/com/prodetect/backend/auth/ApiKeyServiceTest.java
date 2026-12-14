package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ApiKeyServiceTest {

    @Test
    void createsAndAuthenticatesInstitutionScopedApiKey() {
        ApiKeyRepository keyRepository = mock(ApiKeyRepository.class);
        InstitutionRepository institutionRepository =
                mock(InstitutionRepository.class);
        Institution institution = new Institution();
        institution.setId("bank-1");
        institution.setStatus("ACTIVE");
        when(institutionRepository.findById("bank-1"))
                .thenReturn(Optional.of(institution));
        when(keyRepository.save(any(ApiKey.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        ApiKeyService service = new ApiKeyService(
                keyRepository,
                institutionRepository,
                mock(AuditService.class)
        );
        AuthRequests.ApiKeyResponse response =
                service.create("bank-1", "Transactions", "admin-1");

        ApiKey key = new ApiKey();
        key.setInstitutionId("bank-1");
        key.setStatus("ACTIVE");
        when(keyRepository.findByKeyHash(
                SecurityHash.sha256(response.key())
        )).thenReturn(Optional.of(key));

        AuthenticatedIdentity identity =
                service.authenticate(response.key());

        assertEquals("bank-1", identity.institutionId());
        assertEquals("API_KEY", identity.role());
    }

    @Test
    void rejectsRevokedApiKey() {
        ApiKeyRepository keyRepository = mock(ApiKeyRepository.class);
        ApiKey key = new ApiKey();
        key.setStatus("REVOKED");
        when(keyRepository.findByKeyHash(any()))
                .thenReturn(Optional.of(key));

        ApiKeyService service = new ApiKeyService(
                keyRepository,
                mock(InstitutionRepository.class),
                mock(AuditService.class)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.authenticate("pd_live_invalid")
        );
    }
}