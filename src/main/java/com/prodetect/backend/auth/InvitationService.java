package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class InvitationService {

    private final InvitationTokenRepository tokenRepository;
    private final UserAccountRepository userRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final String invitationBaseUrl;
    private final long expirationMinutes;

    public InvitationService(
            InvitationTokenRepository tokenRepository,
            UserAccountRepository userRepository,
            EmailService emailService,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            @Value("${app.invitation-base-url}") String invitationBaseUrl,
            @Value("${app.invitation.expiration-minutes:1440}") long expirationMinutes
    ) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.emailService = emailService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.invitationBaseUrl = invitationBaseUrl;
        this.expirationMinutes = expirationMinutes;
    }

    @Transactional
    public void createInvitation(UserAccount user, String actorUserId) {
        Instant now = Instant.now();
        for (InvitationToken existing :
                tokenRepository.findAllByUserId(user.getId())) {
            if (existing.getUsedAt() == null
                    && existing.getRevokedAt() == null) {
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
        token.setExpiresAt(now.plus(expirationMinutes, ChronoUnit.MINUTES));
        token.setCreatedAt(now);
        tokenRepository.save(token);

        String link = invitationBaseUrl + "?token="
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
        InvitationToken token = tokenRepository.findByTokenHash(
                        SecurityHash.sha256(rawToken))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invitation token is invalid."
                ));
        if (token.getUsedAt() != null
                || token.getRevokedAt() != null
                || token.getExpiresAt().isBefore(Instant.now())) {
            throw new IllegalArgumentException(
                    "Invitation token is expired, revoked, or already used."
            );
        }
        UserAccount user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invitation user not found."
                ));
        if (!"INVITED".equals(user.getStatus())) {
            throw new IllegalArgumentException(
                    "User is no longer awaiting invitation acceptance."
            );
        }
        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus("ACTIVE");
        user.setActivatedAt(now);
        user.setUpdatedAt(now);
        userRepository.save(user);
        token.setUsedAt(now);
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
            if (token.getUsedAt() == null && token.getRevokedAt() == null) {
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
}