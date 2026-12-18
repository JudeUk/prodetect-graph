package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Set;

@Service
public class SmtpEmailService implements EmailService {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(SmtpEmailService.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String smtpHost;
    private final String smtpPort;
    private final String smtpSsl;
    private final String smtpStartTls;

    public SmtpEmailService(
            JavaMailSender mailSender,
            @Value("${app.email.from:}") String fromAddress,
            @Value("${spring.mail.host:}") String smtpHost,
            @Value("${spring.mail.port:465}") String smtpPort,
            @Value("${spring.mail.properties.mail.smtp.ssl.enable:false}") String smtpSsl,
            @Value("${spring.mail.properties.mail.smtp.starttls.enable:false}") String smtpStartTls
    ) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.smtpHost = smtpHost;
        this.smtpPort = smtpPort;
        this.smtpSsl = smtpSsl;
        this.smtpStartTls = smtpStartTls;
    }

    @Override
    public void sendInvitation(
            String email,
            String firstName,
            String invitationLink
    ) {
        send(
                email,
                "Activate your ProDetect account",
                "Hello " + firstName + ",\n\n"
                        + "Activate your account using this link:\n"
                        + invitationLink + "\n\n"
                        + "This link is single-use and expires.",
                "invitation"
        );
    }

    @Override
    public void sendPasswordReset(
            String email,
            String firstName,
            String resetLink
    ) {
        send(
                email,
                "Reset your ProDetect password",
                "Hello " + firstName + ",\n\n"
                        + "Reset your password using this link:\n"
                        + resetLink + "\n\n"
                        + "This link is single-use and expires.",
                "password-reset"
        );
    }

    private void send(String recipient, String subject, String body, String messageType) {
        LOGGER.info("{}SMTP send begins: type={}, host={}, port={}, ssl={}, starttls={}.",
                RecoveryDiagnostics.PREFIX, messageType, safeHost(smtpHost),
                smtpPort.matches("[0-9]{1,5}") ? smtpPort : "<invalid>",
                RecoveryDiagnostics.knownValue(smtpSsl.toLowerCase(java.util.Locale.ROOT), Set.of("true", "false")),
                RecoveryDiagnostics.knownValue(smtpStartTls.toLowerCase(java.util.Locale.ROOT), Set.of("true", "false")));
        if (smtpHost.isBlank() || fromAddress.isBlank()) {
            LOGGER.error("{}Cannot send {} email: SMTP host or sender address is not configured.",
                    RecoveryDiagnostics.PREFIX, messageType);
            throw new IllegalStateException(
                    "Email delivery is not configured."
            );
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(body);
        try {
            LOGGER.info("{}Calling JavaMailSender.send: type={}.", RecoveryDiagnostics.PREFIX, messageType);
            mailSender.send(message);
            LOGGER.info("{}JavaMailSender.send returned successfully: type={}.", RecoveryDiagnostics.PREFIX, messageType);
        } catch (MailException failure) {
            LOGGER.error("{}SMTP delivery failed for {} email ({}); exception details redacted.",
                    RecoveryDiagnostics.PREFIX, messageType, failure.getClass().getName(),
                    RecoveryDiagnostics.sanitized(failure));
            throw new IllegalStateException(
                    "Email delivery failed (" + failure.getClass().getSimpleName() + ")."
            );
        } catch (RuntimeException failure) {
            LOGGER.error("{}SMTP send failed for {} email ({}); exception details redacted.",
                    RecoveryDiagnostics.PREFIX, messageType, failure.getClass().getName(),
                    RecoveryDiagnostics.sanitized(failure));
            throw failure;
        }
    }

    private static String safeHost(String host) {
        return host.matches("[A-Za-z0-9.-]{1,253}") ? host : "<invalid>";
    }
}