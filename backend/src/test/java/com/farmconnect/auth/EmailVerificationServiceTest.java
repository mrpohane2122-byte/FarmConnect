package com.farmconnect.auth;

import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.AuthProvider;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import com.farmconnect.user.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailVerificationServiceTest {
    private final UserAccountRepository users = mock(UserAccountRepository.class);
    private final EmailVerificationTokenRepository tokens = mock(EmailVerificationTokenRepository.class);
    private final PasswordResetEmailService email = mock(PasswordResetEmailService.class);
    private final EmailVerificationService service =
            new EmailVerificationService(users, tokens, email, Duration.ofHours(24));

    @Test
    void verificationActivatesEmailWithoutApprovingDriverApplication() {
        UUID userId = UUID.randomUUID();
        EmailVerificationToken token = new EmailVerificationToken(
                userId, "hashed-token", Instant.now().plusSeconds(600));
        UserAccount driver = new UserAccount(
                "Mira Singh",
                "mira@example.com",
                "encoded-password",
                null,
                AuthProvider.LOCAL,
                UserRole.DELIVERY_PARTNER,
                AccountStatus.PENDING_APPROVAL,
                "555-0123",
                null,
                null,
                null,
                false);
        when(tokens.findByTokenHashAndUsedAtIsNull(anyString())).thenReturn(Optional.of(token));
        when(users.findById(userId)).thenReturn(Optional.of(driver));

        EmailVerificationService.VerificationResult result = service.verify("raw-token");

        assertTrue(driver.isEmailVerified());
        assertFalse(driver.isEnabled());
        assertEquals("DELIVERY_PARTNER", result.role());
        assertEquals("PENDING_APPROVAL", result.status());
        assertNotNull(token.getUsedAt());
    }

    @Test
    void verificationRejectsExpiredToken() {
        EmailVerificationToken token = new EmailVerificationToken(
                UUID.randomUUID(), "hashed-token", Instant.now().minusSeconds(1));
        when(tokens.findByTokenHashAndUsedAtIsNull(anyString())).thenReturn(Optional.of(token));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.verify("raw-token"));

        assertEquals(400, exception.getStatusCode().value());
    }

    @Test
    void verificationRequestsUseTheSameFlowForEveryRole() {
        when(tokens.countByUserIdAndCreatedAtAfter(any(), any())).thenReturn(0L);
        when(tokens.findAllByUserIdAndUsedAtIsNull(any())).thenReturn(List.of());
        when(email.sendVerificationLink(anyString(), anyString())).thenReturn(true);

        for (UserRole role : UserRole.values()) {
            String address = role.name().toLowerCase(java.util.Locale.ROOT) + "@example.com";
            AccountStatus status = role == UserRole.FARMER || role == UserRole.DELIVERY_PARTNER
                    ? AccountStatus.PENDING_APPROVAL
                    : AccountStatus.ACTIVE;
            UserAccount account = new UserAccount(
                    role.name(),
                    address,
                    "encoded-password",
                    null,
                    AuthProvider.LOCAL,
                    role,
                    status,
                    null,
                    null,
                    null,
                    null,
                    false);
            when(users.findByEmailIgnoreCase(address)).thenReturn(Optional.of(account));

            service.requestVerification(address);
        }

        verify(tokens, times(UserRole.values().length)).save(any(EmailVerificationToken.class));
        verify(email, times(UserRole.values().length)).sendVerificationLink(anyString(), anyString());
    }

    @Test
    void publicRoleAliasMapsDriverToExistingDeliveryPartnerRole() {
        assertEquals(UserRole.DELIVERY_PARTNER, UserRole.fromValue("DRIVER"));
    }
}
