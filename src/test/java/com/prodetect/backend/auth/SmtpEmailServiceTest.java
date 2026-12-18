package com.prodetect.backend.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SmtpEmailServiceTest {

    @Test
    void sendsInvitationWhenEmailIsConfigured() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SmtpEmailService service = new SmtpEmailService(
                mailSender,
                "no-reply@example.test",
                "smtp.example.test", "465", "true", "false"
        );

        service.sendInvitation(
                "admin@example.test",
                "Jane",
                "https://example.test/activate?token=raw"
        );

        var message = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(message.capture());
        assertEquals("no-reply@example.test", message.getValue().getFrom());
        assertEquals("admin@example.test", message.getValue().getTo()[0]);
    }

    @Test
    void sendsPasswordResetFromConfiguredSender() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SmtpEmailService service = new SmtpEmailService(
                mailSender,
                "info@prodetect.live",
                "smtp.hostinger.com", "465", "true", "false"
        );

        service.sendPasswordReset(
                "admin@example.test",
                "Jane",
                "https://example.test/reset?token=raw"
        );

        var message = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(message.capture());
        assertEquals("info@prodetect.live", message.getValue().getFrom());
        assertEquals("admin@example.test", message.getValue().getTo()[0]);
        org.junit.jupiter.api.Assertions.assertTrue(
                message.getValue().getText().contains("https://example.test/reset?token=raw"));
    }

    @Test
    void failsClearlyWhenEmailIsNotConfigured() {
        SmtpEmailService service = new SmtpEmailService(
                mock(JavaMailSender.class),
                "",
                "", "465", "true", "false"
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

    @Test
    void deliveryFailureDoesNotExposeMessageContents() {
        JavaMailSender sender = mock(JavaMailSender.class);
        doThrow(new MailSendException("sensitive-token"))
                .when(sender).send(any(SimpleMailMessage.class));
        SmtpEmailService service = new SmtpEmailService(sender, "from@example.test", "smtp.example.test",
                "465", "true", "false");
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.sendInvitation("admin@example.test", "Admin", "sensitive-token"));
        assertFalse(failure.toString().contains("sensitive-token"));
    }
}
