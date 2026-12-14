package com.farmconnect.auth;

import com.farmconnect.auth.AuthController.AuthResponse;
import com.farmconnect.auth.AuthController.ConsumerDetails;
import com.farmconnect.auth.AuthController.FarmerDetails;
import com.farmconnect.auth.AuthController.RegisterRequest;
import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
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
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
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
                passwordEncoder,
                authenticationManager,
                jwtService,
                googleVerifier,
                piiCipher,
                Duration.ofDays(30));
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
        when(jwtService.issueToken(any(UserAccount.class))).thenReturn("signed-token");

        AuthResponse response = authService.register(request);

        ArgumentCaptor<UserAccount> savedUser = ArgumentCaptor.forClass(UserAccount.class);
        verify(users).save(savedUser.capture());
        assertEquals("Asha Rao", savedUser.getValue().getName());
        assertEquals("asha@example.com", savedUser.getValue().getEmail());
        assertEquals("encoded-password", savedUser.getValue().getPassword());
        assertEquals(UserRole.CONSUMER, savedUser.getValue().getRole());
        assertEquals("ACTIVE", response.status());
        assertEquals("signed-token", response.token());
        assertEquals("CONSUMER", response.role());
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
        when(jwtService.issueToken(any(UserAccount.class))).thenReturn("signed-token");

        AuthResponse response = authService.register(request);

        ArgumentCaptor<UserAccount> savedUser = ArgumentCaptor.forClass(UserAccount.class);
        verify(users).save(savedUser.capture());
        assertEquals("asha", savedUser.getValue().getName());
        assertNull(savedUser.getValue().getPhone());
        assertEquals("ACTIVE", response.status());
        assertEquals("signed-token", response.token());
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
}
