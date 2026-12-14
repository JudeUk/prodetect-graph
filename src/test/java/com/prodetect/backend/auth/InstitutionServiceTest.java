package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InstitutionServiceTest {

    @Test
    void createsInstitutionWithGeneratedIdAndActiveStatus() {
        InstitutionRepository repository =
                mock(InstitutionRepository.class);
        when(repository.findByOfficialEmail("bank@example.test"))
                .thenReturn(Optional.empty());
        when(repository.save(any(Institution.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        InstitutionService service = new InstitutionService(
                repository,
                mock(AuditService.class)
        );
        Institution institution = service.create(
                new AuthRequests.InstitutionRequest(
                        "Example Bank",
                        "Bank",
                        "Nigeria",
                        "bank@example.test",
                        "Jane Doe",
                        "Active"
                ),
                "super-admin"
        );

        assertEquals("Example Bank", institution.getName());
        assertEquals("BANK", institution.getInstitutionType());
        assertEquals("ACTIVE", institution.getStatus());
        assertEquals(false, institution.getId().isBlank());
    }

    @Test
    void rejectsUnsupportedInstitutionType() {
        InstitutionService service = new InstitutionService(
                mock(InstitutionRepository.class),
                mock(AuditService.class)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.create(
                        new AuthRequests.InstitutionRequest(
                                "Example",
                                "UNSUPPORTED",
                                "Nigeria",
                                "bank@example.test",
                                "Jane Doe",
                                "Active"
                        ),
                        "super-admin"
                )
        );
    }
}