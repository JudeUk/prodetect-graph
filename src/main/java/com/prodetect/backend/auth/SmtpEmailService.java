package com.prodetect.backend.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class SmtpEmailService implements EmailService {

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String smtpHost;

    public SmtpEmailService(
            JavaMailSender mailSender,
            @Value("${app.email.from:}") String fromAddress,
            @Value("${spring.mail.host:}") String smtpHost
    ) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.smtpHost = smtpHost;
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
                        + "This link is single-use and expires."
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
                        + "This link is single-use and expires."
        );
    }

    private void send(String recipient, String subject, String body) {
        if (smtpHost.isBlank() || fromAddress.isBlank()) {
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
            mailSender.send(message);
        } catch (MailException failure) {
            throw new IllegalStateException(
                    "Email delivery failed (" + failure.getClass().getSimpleName() + ")."
            );
        }
    }
}