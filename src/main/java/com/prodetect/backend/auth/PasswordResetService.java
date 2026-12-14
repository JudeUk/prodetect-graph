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
public class PasswordResetService {

    private final PasswordResetTokenRepository tokenRepository;
    private final UserAccountRepository userRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final String resetBaseUrl;
    private final long expirationMinutes;

    public PasswordResetService(
            PasswordResetTokenRepository tokenRepository,
            UserAccountRepository userRepository,
            EmailService emailService,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            @Value("${app.password-reset-base-url}") String resetBaseUrl,
            @Value("${app.password-reset.expiration-minutes:30}") long expirationMinutes
    ) {
        this.tokenRepository = tokenRepository;
        this.userRepository = userRepository;
        this.emailService = emailService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.resetBaseUrl = resetBaseUrl;
        this.expirationMinutes = expirationMinutes;
    }

    @Transactional
    public void request(String email) {
        UserAccount user = userRepository.findByEmail(email.trim().toLowerCase())
                .orElse(null);
        if (user == null || !"ACTIVE".equals(user.getStatus())) {
            return;
        }
        Instant now = Instant.now();
        String rawToken = SecurityHash.randomToken(32);
        PasswordResetToken token = new PasswordResetToken();
        token.setId(UUID.randomUUID().toString());
        token.setUserId(user.getId());
        token.setInstitutionId(user.getInstitutionId());
        token.setTokenHash(SecurityHash.sha256(rawToken));
        token.setExpiresAt(now.plus(expirationMinutes, ChronoUnit.MINUTES));
        token.setCreatedAt(now);
        tokenRepository.save(token);

        String link = resetBaseUrl + "?token="
                + URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        emailService.sendPasswordReset(
                user.getEmail(),
                user.getFirstName(),
                link
        );
        auditService.record(user.getId(), user.getInstitutionId(),
                "PASSWORD_RESET_REQUESTED");
    }

    @Transactional
    public void confirm(String rawToken, String password) {
        PasswordResetToken token = tokenRepository.findByTokenHash(
                        SecurityHash.sha256(rawToken))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Password reset token is invalid."
                ));
        if (token.getUsedAt() != null || token.getRevokedAt() != null
                || token.getExpiresAt().isBefore(Instant.now())) {
            throw new IllegalArgumentException(
                    "Password reset token is expired, revoked, or already used."
            );
        }
        UserAccount user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Password reset user not found."
                ));
        Instant now = Instant.now();
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setUpdatedAt(now);
        userRepository.save(user);
        token.setUsedAt(now);
        tokenRepository.save(token);
        auditService.record(user.getId(), user.getInstitutionId(),
                "PASSWORD_RESET_COMPLETED");
    }
}
