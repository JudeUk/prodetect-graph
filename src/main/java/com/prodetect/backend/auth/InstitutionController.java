package com.prodetect.backend.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/institutions")
public class InstitutionController {

    private final InstitutionService institutionService;
    private final UserService userService;
    private final ApiKeyService apiKeyService;

    public InstitutionController(
            InstitutionService institutionService,
            UserService userService,
            ApiKeyService apiKeyService
    ) {
        this.institutionService = institutionService;
        this.userService = userService;
        this.apiKeyService = apiKeyService;
    }

    @PostMapping
    @PreAuthorize("hasRole('PRODETECT_SUPER_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public Institution create(
            @Valid @RequestBody AuthRequests.InstitutionRequest request
    ) {
        return institutionService.create(
                request,
                InstitutionAccess.currentIdentity().userId()
        );
    }

    @GetMapping
    @PreAuthorize("hasRole('PRODETECT_SUPER_ADMIN')")
    public List<Institution> list() {
        return institutionService.list();
    }

    @GetMapping("/{institutionId}")
    @PreAuthorize("hasRole('PRODETECT_SUPER_ADMIN')")
    public Institution get(@PathVariable String institutionId) {
        return institutionService.get(institutionId);
    }

    @PutMapping("/{institutionId}")
    @PreAuthorize("hasRole('PRODETECT_SUPER_ADMIN')")
    public Institution update(
            @PathVariable String institutionId,
            @Valid @RequestBody AuthRequests.InstitutionRequest request
    ) {
        return institutionService.update(
                institutionId,
                request,
                InstitutionAccess.currentIdentity().userId()
        );
    }

    @PatchMapping("/{institutionId}/status")
    @PreAuthorize("hasRole('PRODETECT_SUPER_ADMIN')")
    public Institution setStatus(
            @PathVariable String institutionId,
            @Valid @RequestBody AuthRequests.StatusRequest request
    ) {
        return institutionService.setStatus(
                institutionId,
                request.status(),
                InstitutionAccess.currentIdentity().userId()
        );
    }

    @PostMapping("/{institutionId}/admins")
    @PreAuthorize("hasRole('PRODETECT_SUPER_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthRequests.UserResponse createFirstAdmin(
            @PathVariable String institutionId,
            @Valid @RequestBody AuthRequests.InstitutionAdminRequest request
    ) {
        return AuthRequests.userResponse(
                userService.createFirstInstitutionAdmin(
                        institutionId,
                        request,
                        InstitutionAccess.currentIdentity().userId()
                )
        );
    }

    @PostMapping("/{institutionId}/api-keys")
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthRequests.ApiKeyResponse createApiKey(
            @PathVariable String institutionId,
            @Valid @RequestBody AuthRequests.ApiKeyRequest request
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return apiKeyService.create(
                institutionId,
                request.name(),
                InstitutionAccess.currentIdentity().userId()
        );
    }

    @GetMapping("/{institutionId}/api-keys")
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    public List<AuthRequests.ApiKeySummary> listApiKeys(
            @PathVariable String institutionId
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        return apiKeyService.list(institutionId).stream()
                .map(AuthRequests::apiKeySummary)
                .toList();
    }

    @DeleteMapping("/{institutionId}/api-keys/{keyId}")
    @PreAuthorize("hasRole('INSTITUTION_ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeApiKey(
            @PathVariable String institutionId,
            @PathVariable String keyId
    ) {
        InstitutionAccess.requireInstitution(institutionId);
        apiKeyService.revoke(
                institutionId,
                keyId,
                InstitutionAccess.currentIdentity().userId()
        );
    }
}
