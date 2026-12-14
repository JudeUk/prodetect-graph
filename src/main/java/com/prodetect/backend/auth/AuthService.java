package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class AuthService {

    private final UserAccountRepository userRepository;
    private final InstitutionRepository institutionRepository;
    private final SessionTokenRepository sessionTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final long expirationMinutes;

    public AuthService(
            UserAccountRepository userRepository,
            InstitutionRepository institutionRepository,
            SessionTokenRepository sessionTokenRepository,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            @Value("${app.session.expiration-minutes:480}") long expirationMinutes
    ) {
        this.userRepository = userRepository;
        this.institutionRepository = institutionRepository;
        this.sessionTokenRepository = sessionTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.expirationMinutes = expirationMinutes;
    }

    @Transactional
    public AuthRequests.AuthResponse login(
            AuthRequests.LoginRequest request
    ) {
        UserAccount user = userRepository.findByEmail(
                        request.email().trim().toLowerCase())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invalid email or password."
                ));
        if (!"ACTIVE".equals(user.getStatus())
                || user.getPasswordHash() == null
                || !passwordEncoder.matches(
                        request.password(),
                        user.getPasswordHash()
                )) {
            throw new IllegalArgumentException(
                    "Invalid email or password."
            );
        }
        validateInstitutionAccess(user);

        Instant now = Instant.now();
        String rawToken = SecurityHash.randomToken(32);
        SessionToken token = new SessionToken();
        token.setId(UUID.randomUUID().toString());
        token.setTokenHash(SecurityHash.sha256(rawToken));
        token.setUserId(user.getId());
        token.setExpiresAt(now.plus(expirationMinutes, ChronoUnit.MINUTES));
        token.setCreatedAt(now);
        sessionTokenRepository.save(token);
        auditService.record(user.getId(), user.getInstitutionId(),
                "LOGIN");

        return new AuthRequests.AuthResponse(
                rawToken,
                "Bearer",
                expirationMinutes * 60,
                user.getId(),
                user.getRole(),
                user.getInstitutionId()
        );
    }

    @Transactional
    public void logout(String rawToken) {
        SessionToken token = sessionTokenRepository.findByTokenHash(
                        SecurityHash.sha256(rawToken))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Session token is invalid."
                ));
        if (token.getRevokedAt() == null) {
            token.setRevokedAt(Instant.now());
            sessionTokenRepository.save(token);
        }
        userRepository.findById(token.getUserId()).ifPresent(user ->
                auditService.record(user.getId(), user.getInstitutionId(),
                        "LOGOUT")
        );
    }

    @Transactional(readOnly = true)
    public AuthenticatedIdentity authenticateSession(String rawToken) {
        SessionToken token = sessionTokenRepository.findByTokenHash(
                        SecurityHash.sha256(rawToken))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Session token is invalid."
                ));
        if (token.getRevokedAt() != null
                || token.getExpiresAt().isBefore(Instant.now())) {
            throw new IllegalArgumentException(
                    "Session token is expired or revoked."
            );
        }
        UserAccount user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Session user not found."
                ));
        if (!"ACTIVE".equals(user.getStatus())) {
            throw new IllegalArgumentException(
                    "User account is not active."
            );
        }
        validateInstitutionAccess(user);
        return new AuthenticatedIdentity(
                user.getId(),
                user.getInstitutionId(),
                user.getRole(),
                user.getStatus()
        );
    }

    private void validateInstitutionAccess(UserAccount user) {
        if ("PRODETECT_SUPER_ADMIN".equals(user.getRole())) {
            return;
        }
        Institution institution = institutionRepository.findById(
                        user.getInstitutionId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Institution not found."
                ));
        if (!"ACTIVE".equals(institution.getStatus())) {
            throw new IllegalArgumentException(
                    "Institution is not active."
            );
        }
    }
}