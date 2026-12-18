package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class InvitationService {

    private final InvitationTokenRepository tokenRepository;
    private final UserAccountRepository userRepository;
    private final InstitutionRepository institutionRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final String invitationBaseUrl;
    private final long expirationMinutes;

    public InvitationService(
            InvitationTokenRepository tokenRepository,
            UserAccountRepository userRepository,
            InstitutionRepository institutionRepository,
            EmailService emailService,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            @Value("${app.base-url}") String invitationBaseUrl,
            @Value("${app.invitation.expiration-minutes:1440}") long expirationMinutes
    ) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.institutionRepository = institutionRepository;
        this.emailService = emailService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        URI base = URI.create(invitationBaseUrl);
        boolean localHttp = "http".equalsIgnoreCase(base.getScheme())
                && ("localhost".equalsIgnoreCase(base.getHost())
                    || "127.0.0.1".equals(base.getHost()));
        if (base.getHost() == null || base.getUserInfo() != null
                || base.getQuery() != null || base.getFragment() != null
                || !("https".equalsIgnoreCase(base.getScheme()) || localHttp)) {
            throw new IllegalArgumentException(
                    "APP_BASE_URL must be an HTTPS URL (HTTP is allowed for localhost).");
        }
        if (expirationMinutes <= 0) {
            throw new IllegalArgumentException("Invitation expiration must be positive.");
        }
        this.invitationBaseUrl = invitationBaseUrl.replaceAll("/+$", "");
        this.expirationMinutes = expirationMinutes;
    }
    @Transactional
    public void createInvitation(UserAccount user, String actorUserId) {
        Instant now = Instant.now();
        for (InvitationToken existing :
                tokenRepository.findAllByUserId(user.getId())) {
            if (existing.getUsedAt() == null && !"USED".equals(existing.getStatus())
                    && existing.getRevokedAt() == null) {
                existing.setStatus(invalidationStatus(existing, now));
                existing.setRevokedAt(now);
                tokenRepository.save(existing);
            }
        }

        String rawToken = SecurityHash.randomToken(32);
        InvitationToken token = new InvitationToken();
        token.setId(UUID.randomUUID().toString());
        token.setTokenHash(SecurityHash.sha256(rawToken));
        token.setUserId(user.getId());
        token.setInstitutionId(user.getInstitutionId());
        token.setStatus("PENDING");
        token.setExpiresAt(now.plus(expirationMinutes, ChronoUnit.MINUTES));
        token.setCreatedAt(now);
        tokenRepository.save(token);

        String link = invitationBaseUrl + "/activate-account?token="
                + URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        emailService.sendInvitation(
                user.getEmail(),
                user.getFirstName(),
                link
        );
        auditService.record(actorUserId, user.getInstitutionId(),
                "USER_INVITED");
    }

    @Transactional
    public UserAccount accept(String rawToken, String password) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Invitation token is invalid.");
        }
        if (password == null || password.isBlank() || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException(
                    "Password must contain at least 12 characters and at most 72 UTF-8 bytes.");
        }
        InvitationToken token = tokenRepository.lockByTokenHash(
                        SecurityHash.sha256(rawToken))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invitation token is invalid."
                ));
        if (token.getUsedAt() != null
                || token.getRevokedAt() != null
                || "USED".equals(token.getStatus())
                || "REVOKED".equals(token.getStatus())
                || "EXPIRED".equals(token.getStatus())
                || token.getExpiresAt() == null
                || !token.getExpiresAt().isAfter(Instant.now())) {
            throw new IllegalArgumentException(
                    "Invitation token is expired, revoked, or already used."
            );
        }
        UserAccount user = userRepository.lockById(token.getUserId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invitation user not found."
                ));
        if (!"INVITED".equals(user.getStatus())) {
            throw new IllegalArgumentException(
                    "User is no longer awaiting invitation acceptance."
            );
        }
        if (!Objects.equals(token.getInstitutionId(), user.getInstitutionId())
                || user.getRole() == null
                || !Set.of("PRODETECT_SUPER_ADMIN", "INSTITUTION_ADMIN", "ANALYST")
                        .contains(user.getRole())) {
            throw new IllegalArgumentException("Invitation account is invalid.");
        }
        if (!"PRODETECT_SUPER_ADMIN".equals(user.getRole())) {
            if (user.getInstitutionId() == null) {
                throw new IllegalArgumentException("Invitation account is invalid.");
            }
            Institution institution = institutionRepository.lockById(user.getInstitutionId())
                    .orElseThrow(() -> new IllegalArgumentException("Institution not found."));
            if (!"ACTIVE".equals(institution.getStatus())) {
                throw new IllegalArgumentException("Institution is not active.");
            }
        } else if (user.getInstitutionId() != null) {
            throw new IllegalArgumentException("Invitation account is invalid.");
        }
        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus("ACTIVE");
        user.setActivatedAt(now);
        user.setUpdatedAt(now);
        userRepository.save(user);
        token.setUsedAt(now);
        token.setStatus("USED");
        tokenRepository.save(token);
        auditService.record(user.getId(), user.getInstitutionId(),
                "INVITATION_ACCEPTED");
        return user;
    }

    @Transactional
    public void revoke(String userId, String actorUserId) {
        Instant now = Instant.now();
        boolean revoked = false;
        for (InvitationToken token :
                tokenRepository.findAllByUserId(userId)) {
            if (token.getUsedAt() == null && !"USED".equals(token.getStatus())
                    && token.getRevokedAt() == null) {
                token.setStatus(invalidationStatus(token, now));
                token.setRevokedAt(now);
                tokenRepository.save(token);
                revoked = true;
            }
        }
        if (!revoked) {
            throw new IllegalArgumentException(
                    "No outstanding invitation was found."
            );
        }
        UserAccount user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "User not found."
                ));
        auditService.record(actorUserId, user.getInstitutionId(),
                "INVITATION_REVOKED");
    }

    private String invalidationStatus(InvitationToken token, Instant now) {
        if ("REVOKED".equals(token.getStatus())) {
            return "REVOKED";
        }
        return "EXPIRED".equals(token.getStatus()) || (token.getExpiresAt() != null
                && !token.getExpiresAt().isAfter(now)) ? "EXPIRED" : "REVOKED";
    }
}