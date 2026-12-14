package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SmtpEmailServiceTest {

    @Test
    void sendsInvitationWhenEmailIsConfigured() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SmtpEmailService service = new SmtpEmailService(
                mailSender,
                "no-reply@example.test",
                "smtp.example.test"
        );

        service.sendInvitation(
                "admin@example.test",
                "Jane",
                "https://example.test/activate?token=raw"
        );

        verify(mailSender).send(any(SimpleMailMessage.class));
    }

    @Test
    void failsClearlyWhenEmailIsNotConfigured() {
        SmtpEmailService service = new SmtpEmailService(
                mock(JavaMailSender.class),
                "",
                ""
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.sendInvitation(
                        "admin@example.test",
                        "Jane",
                        "https://example.test/activate?token=raw"
                )
        );
    }
}
