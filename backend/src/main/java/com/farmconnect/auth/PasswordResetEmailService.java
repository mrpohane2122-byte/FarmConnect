package com.farmconnect.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class PasswordResetEmailService {
    private static final Logger LOGGER = LoggerFactory.getLogger(PasswordResetEmailService.class);

    private final JavaMailSender mailSender;
    private final String resetUrl;
    private final String verificationUrl;
    private final String fromAddress;

    public PasswordResetEmailService(
            JavaMailSender mailSender,
            @Value("${farmconnect.password-reset.reset-url}") String resetUrl,
            @Value("${farmconnect.email-verification.url:http://localhost:5173/verify-email}") String verificationUrl,
            @Value("${farmconnect.password-reset.from}") String fromAddress) {
        this.mailSender = mailSender;
        this.resetUrl = resetUrl;
        this.verificationUrl = verificationUrl;
        this.fromAddress = fromAddress;
    }

    public boolean sendResetLink(String recipient, String token) {
        String resetLink = UriComponentsBuilder.fromUriString(resetUrl)
                .queryParam("token", token)
                .build()
                .encode()
                .toUriString();
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(recipient);
        message.setSubject("Reset your FarmConnect password");
        message.setText("""
                We received a request to reset your FarmConnect password.

                Use this link within 30 minutes:
                %s

                If you did not request this, you can ignore this email.
                """.formatted(resetLink));
        try {
            mailSender.send(message);
            return true;
        } catch (MailException exception) {
            LOGGER.error("Could not send password reset email.", exception);
            return false;
        }
    }

    public boolean sendVerificationLink(String recipient, String token) {
        String verificationLink = UriComponentsBuilder.fromUriString(verificationUrl)
                .queryParam("token", token)
                .build()
                .encode()
                .toUriString();
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(recipient);
        message.setSubject("Verify your FarmConnect email");
        message.setText("""
                Verify your email address to activate your FarmConnect account:

                %s

                This link expires in 24 hours. If you did not create an account, you can ignore this email.
                """.formatted(verificationLink));
        try {
            mailSender.send(message);
            return true;
        } catch (MailException exception) {
            LOGGER.error("Could not send email verification message.", exception);
            return false;
        }
    }

    public boolean sendPasswordChangedConfirmation(String recipient) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(recipient);
        message.setSubject("Your FarmConnect password was changed");
        message.setText("""
                Your FarmConnect password was changed successfully.

                If you did not make this change, contact FarmConnect support immediately.
                """);
        try {
            mailSender.send(message);
            return true;
        } catch (MailException exception) {
            LOGGER.error("Could not send password change confirmation email.", exception);
            return false;
        }
    }
}
