package com.farmconnect.auth;

import com.farmconnect.auth.AuthController.AuthResponse;
import com.farmconnect.auth.AuthController.ConsumerDetails;
import com.farmconnect.auth.AuthController.FarmerDetails;
import com.farmconnect.auth.AuthController.RegisterRequest;
import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.AuthProvider;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import com.farmconnect.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock
    private UserAccountRepository users;

    @Mock
    private FarmerProfileRepository farmers;

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private RefreshTokenRepository refreshTokens;

    @Mock
    private PasswordResetTokenRepository passwordResetTokens;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtService jwtService;

    private AuthService authService;

    @Mock
    private GoogleIdentityTokenVerifier googleVerifier;

    @Mock
    private PiiCipher piiCipher;

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                users,
                farmers,
                jdbc,
                refreshTokens,
                passwordResetTokens,
                passwordEncoder,
                authenticationManager,
                jwtService,
                googleVerifier,
                piiCipher,
                Duration.ofDays(30),
                Duration.ofMinutes(30));
    }

    @Test
    void registrationCreatesConsumerAccountWithEncodedPassword() {
        RegisterRequest request = new RegisterRequest(
                "  Asha Rao  ",
                " ASHA@example.com ",
                "a-very-safe-password",
                "555-0101",
                UserRole.CONSUMER,
                new ConsumerDetails("12 Farm Road", "Pune", "411001"),
                null);
        when(users.existsByEmailIgnoreCase("ASHA@example.com")).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("encoded-password");
        when(users.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));
        AuthResponse response = authService.register(request);

        ArgumentCaptor<UserAccount> savedUser = ArgumentCaptor.forClass(UserAccount.class);
        verify(users).save(savedUser.capture());
        assertEquals("Asha Rao", savedUser.getValue().getName());
        assertEquals("asha@example.com", savedUser.getValue().getEmail());
        assertEquals("encoded-password", savedUser.getValue().getPassword());
        assertEquals(UserRole.CONSUMER, savedUser.getValue().getRole());
        assertEquals("ACTIVE", response.status());
        assertNull(response.token());
        assertEquals("CONSUMER", response.role());
        assertEquals(false, response.emailVerified());
    }

    @Test
    void consumerCanRegisterWithOnlyEmailAndPassword() {
        RegisterRequest request = new RegisterRequest(
                null,
                "asha@example.com",
                "a-very-safe-password",
                null,
                UserRole.CONSUMER,
                null,
                null);
        when(users.existsByEmailIgnoreCase(request.email())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("encoded-password");
        when(users.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));
        AuthResponse response = authService.register(request);

        ArgumentCaptor<UserAccount> savedUser = ArgumentCaptor.forClass(UserAccount.class);
        verify(users).save(savedUser.capture());
        assertEquals("asha", savedUser.getValue().getName());
        assertNull(savedUser.getValue().getPhone());
        assertEquals("ACTIVE", response.status());
        assertNull(response.token());
        assertEquals(false, response.emailVerified());
    }

    @Test
    void registrationRejectsAnExistingEmail() {
        RegisterRequest request = new RegisterRequest(
                "Asha Rao",
                "asha@example.com",
                "a-very-safe-password",
                "555-0101",
                UserRole.CONSUMER,
                new ConsumerDetails("12 Farm Road", "Pune", "411001"),
                null);
        when(users.existsByEmailIgnoreCase(request.email())).thenReturn(true);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> authService.register(request));

        assertEquals(409, exception.getStatusCode().value());
    }

    @Test
    void farmerRegistrationIsPendingAndDoesNotIssueAnAccessToken() {
        RegisterRequest request = new RegisterRequest(
                "Ravi Patel",
                "ravi@example.com",
                "a-very-safe-password",
                "555-0101",
                UserRole.FARMER,
                null,
                new FarmerDetails(
                        "Green Acres",
                        "1 Farm Road",
                        "Khed",
                        "Pune",
                        "Maharashtra",
                        "410501",
                        new BigDecimal("2.50"),
                        "Tomatoes, spinach",
                        "123456789012",
                        null));
        when(users.existsByEmailIgnoreCase(request.email())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("encoded-password");
        when(users.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(piiCipher.encrypt("123456789012")).thenReturn("v1:encrypted-value");

        AuthResponse response = authService.register(request);

        ArgumentCaptor<FarmerProfile> profile = ArgumentCaptor.forClass(FarmerProfile.class);
        verify(farmers).save(profile.capture());
        assertEquals("v1:encrypted-value", profile.getValue().getAadhaarNumber());
        assertEquals("9012", profile.getValue().getAadhaarLastFour());
        assertEquals("PENDING", profile.getValue().getApprovalStatus());
        assertEquals("PENDING_APPROVAL", response.status());
        assertEquals("FARMER", response.role());
        assertEquals(null, response.token());
    }

    @Test
    void deliveryPartnerRegistrationRequiresApprovalBeforeReceivingTokens() {
        RegisterRequest request = new RegisterRequest(
                "Mira Singh",
                "mira@example.com",
                "a-very-safe-password",
                "555-0123",
                UserRole.DELIVERY_PARTNER,
                null,
                null);
        when(users.existsByEmailIgnoreCase(request.email())).thenReturn(false);
        when(passwordEncoder.encode(request.password())).thenReturn("encoded-password");
        when(users.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuthResponse response = authService.register(request);

        ArgumentCaptor<UserAccount> savedUser = ArgumentCaptor.forClass(UserAccount.class);
        verify(users).save(savedUser.capture());
        assertEquals(UserRole.DELIVERY_PARTNER, savedUser.getValue().getRole());
        assertEquals("Mira Singh", savedUser.getValue().getName());
        assertEquals("555-0123", savedUser.getValue().getPhone());
        assertEquals("PENDING_APPROVAL", response.status());
        assertEquals("DELIVERY_PARTNER", response.role());
        assertNull(response.token());
        assertNull(response.refreshToken());
    }

    @Test
    void registrationCannotCreateAnAdminAccount() {
        RegisterRequest request = new RegisterRequest(
                "Asha Rao",
                "asha@example.com",
                "a-very-safe-password",
                "555-0101",
                UserRole.ADMIN,
                new ConsumerDetails("12 Farm Road", "Pune", "411001"),
                null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> authService.register(request));

        assertEquals(400, exception.getStatusCode().value());
    }

    @Test
    void forgotPasswordCreatesAResetTokenForAnExistingAccount() {
        UserAccount user = new UserAccount(
                "Asha Rao",
                "asha@example.com",
                "encoded-password",
                null,
                AuthProvider.LOCAL,
                UserRole.CONSUMER,
                AccountStatus.ACTIVE,
                null,
                null,
                null,
                null);
        PasswordResetToken previousToken = new PasswordResetToken(
                user.getId(),
                "previous-token-hash",
                Instant.now().plusSeconds(600));
        when(users.findByEmailIgnoreCase("asha@example.com")).thenReturn(Optional.of(user));
        when(passwordResetTokens.findAllByUserIdAndUsedAtIsNull(user.getId()))
                .thenReturn(List.of(previousToken));

        AuthService.PasswordResetRequest response =
                authService.forgotPassword(" ASHA@example.com ");

        assertEquals("asha@example.com", response.email());
        assertNotNull(response.resetToken());
        assertNotNull(previousToken.getUsedAt());
        verify(passwordResetTokens).save(any(PasswordResetToken.class));
    }

    @Test
    void forgotPasswordRateLimitsRepeatedRequests() {
        UserAccount user = new UserAccount(
                "Asha Rao",
                "asha@example.com",
                "encoded-password",
                null,
                AuthProvider.LOCAL,
                UserRole.CONSUMER,
                AccountStatus.ACTIVE,
                null,
                null,
                null,
                null);
        when(users.findByEmailIgnoreCase("asha@example.com")).thenReturn(Optional.of(user));
        when(passwordResetTokens.countByUserIdAndCreatedAtAfter(any(), any()))
                .thenReturn(5L);

        AuthService.PasswordResetRequest response =
                authService.forgotPassword("asha@example.com");

        assertEquals("asha@example.com", response.email());
        assertNull(response.resetToken());
    }

    @Test
    void resetPasswordUpdatesThePasswordAndConsumesTheToken() {
        UserAccount user = new UserAccount(
                "Asha Rao",
                "asha@example.com",
                "old-password",
                null,
                AuthProvider.LOCAL,
                UserRole.CONSUMER,
                AccountStatus.ACTIVE,
                null,
                null,
                null,
                null);
        PasswordResetToken resetToken = new PasswordResetToken(
                user.getId(),
                "reset-token-hash",
                Instant.now().plusSeconds(600));
        when(passwordResetTokens.findByTokenHashAndUsedAtIsNull(any())).thenReturn(Optional.of(resetToken));
        when(users.findById(user.getId())).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("a-new-safe-password")).thenReturn("new-encoded-password");
        when(refreshTokens.findAllByUserIdAndRevokedAtIsNull(user.getId())).thenReturn(List.of());

        authService.resetPassword("raw-reset-token", "a-new-safe-password");

        assertEquals("new-encoded-password", user.getPassword());
        assertNotNull(resetToken.getUsedAt());
    }

    @Test
    void driverPasswordResetDoesNotChangeApprovalOrDeliveryRole() {
        UserAccount driver = new UserAccount(
                "Mira Singh",
                "mira@example.com",
                "old-password",
                null,
                AuthProvider.LOCAL,
                UserRole.DELIVERY_PARTNER,
                AccountStatus.PENDING_APPROVAL,
                "555-0123",
                null,
                null,
                null);
        PasswordResetToken resetToken = new PasswordResetToken(
                driver.getId(),
                "reset-token-hash",
                Instant.now().plusSeconds(600));
        when(passwordResetTokens.findByTokenHashAndUsedAtIsNull(any())).thenReturn(Optional.of(resetToken));
        when(users.findById(resetToken.getUserId())).thenReturn(Optional.of(driver));
        when(passwordEncoder.encode("a-new-safe-password")).thenReturn("new-encoded-password");
        when(refreshTokens.findAllByUserIdAndRevokedAtIsNull(driver.getId())).thenReturn(List.of());

        authService.resetPassword("raw-reset-token", "a-new-safe-password");

        assertEquals("new-encoded-password", driver.getPassword());
        assertEquals(UserRole.DELIVERY_PARTNER, driver.getRole());
        assertEquals(AccountStatus.PENDING_APPROVAL, driver.getStatus());
        assertEquals("555-0123", driver.getPhone());
        assertEquals(false, driver.isEnabled());
    }

    @Test
    void resetPasswordRejectsAnExpiredToken() {
        PasswordResetToken resetToken = new PasswordResetToken(
                java.util.UUID.randomUUID(),
                "reset-token-hash",
                Instant.now().minusSeconds(1));
        when(passwordResetTokens.findByTokenHashAndUsedAtIsNull(any())).thenReturn(Optional.of(resetToken));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> authService.resetPassword("raw-reset-token", "a-new-safe-password"));

        assertEquals(400, exception.getStatusCode().value());
        assertNotNull(resetToken.getUsedAt());
    }

    @Test
    void refreshConsumesAValidTokenOnlyOnce() {
        java.util.UUID userId = java.util.UUID.randomUUID();
        UserAccount user = new UserAccount(
                "Asha Rao", "asha@example.com", "hash", null, AuthProvider.LOCAL,
                UserRole.CONSUMER, AccountStatus.ACTIVE, null,
                null, null, null);
        RefreshToken consumedToken = new RefreshToken(
                userId, "refresh-token-hash", Instant.now().plusSeconds(600));
        when(refreshTokens.consumeIfValid(any(), any())).thenReturn(1, 0);
        when(refreshTokens.findByTokenHash(any())).thenReturn(Optional.of(consumedToken));
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(jwtService.issueToken(user)).thenReturn("access-token");

        AuthResponse first = authService.refresh("raw-refresh-token");
        ResponseStatusException replay = assertThrows(
                ResponseStatusException.class,
                () -> authService.refresh("raw-refresh-token"));

        assertNotNull(first.refreshToken());
        assertEquals(401, replay.getStatusCode().value());
        verify(refreshTokens, times(2)).consumeIfValid(any(), any());
    }

    @Test
    void refreshRejectsARevokedOrExpiredToken() {
        when(refreshTokens.consumeIfValid(any(), any())).thenReturn(0);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> authService.refresh("raw-refresh-token"));

        assertEquals(401, exception.getStatusCode().value());
    }

    @Test
    void failedEmailDeliveryInvalidatesTheResetToken() {
        PasswordResetToken resetToken = new PasswordResetToken(
                java.util.UUID.randomUUID(),
                "reset-token-hash",
                Instant.now().plusSeconds(600));
        when(passwordResetTokens.findByTokenHashAndUsedAtIsNull(any()))
                .thenReturn(Optional.of(resetToken));

        authService.invalidatePasswordResetToken("raw-reset-token");

        assertNotNull(resetToken.getUsedAt());
    }
}
