package com.farmconnect.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PasswordResetEmailServiceTest {
    @Mock
    private JavaMailSender mailSender;

    @Test
    void sendsResetLinkToTheRequestedEmail() {
        PasswordResetEmailService service = new PasswordResetEmailService(
                mailSender,
                "https://farmconnect.example/reset-password",
                "https://farmconnect.example/verify-email",
                "no-reply@farmconnect.example");

        boolean sent = service.sendResetLink("asha@example.com", "raw-reset-token");

        ArgumentCaptor<SimpleMailMessage> messageCaptor =
                ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(messageCaptor.capture());
        SimpleMailMessage message = messageCaptor.getValue();
        assertEquals("no-reply@farmconnect.example", message.getFrom());
        assertEquals("asha@example.com", message.getTo()[0]);
        assertTrue(sent);
        assertTrue(message.getText().contains(
                "https://farmconnect.example/reset-password?token=raw-reset-token"));
    }

    @Test
    void sendsVerificationLinkToTheRequestedEmail() {
        PasswordResetEmailService service = new PasswordResetEmailService(
                mailSender,
                "https://farmconnect.example/reset-password",
                "https://farmconnect.example/verify-email",
                "supportkunal21@gmail.com");

        boolean sent = service.sendVerificationLink("driver@example.com", "verification-token");

        ArgumentCaptor<SimpleMailMessage> messageCaptor =
                ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(messageCaptor.capture());
        SimpleMailMessage message = messageCaptor.getValue();
        assertEquals("supportkunal21@gmail.com", message.getFrom());
        assertEquals("driver@example.com", message.getTo()[0]);
        assertTrue(sent);
        assertTrue(message.getText().contains(
                "https://farmconnect.example/verify-email?token=verification-token"));
    }

    @Test
    void sendsPasswordChangeConfirmation() {
        PasswordResetEmailService service = new PasswordResetEmailService(
                mailSender,
                "https://farmconnect.example/reset-password",
                "https://farmconnect.example/verify-email",
                "supportkunal21@gmail.com");

        boolean sent = service.sendPasswordChangedConfirmation("driver@example.com");

        ArgumentCaptor<SimpleMailMessage> messageCaptor =
                ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(messageCaptor.capture());
        assertEquals("supportkunal21@gmail.com", messageCaptor.getValue().getFrom());
        assertTrue(messageCaptor.getValue().getSubject().contains("password was changed"));
        assertTrue(sent);
    }
}
