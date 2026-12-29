package com.farmconnect.auth;

import com.farmconnect.auth.AuthController.AuthResponse;
import com.farmconnect.auth.AuthController.ConsumerDetails;
import com.farmconnect.auth.AuthController.FarmerDetails;
import com.farmconnect.auth.AuthController.GoogleLoginRequest;
import com.farmconnect.auth.AuthController.LoginRequest;
import com.farmconnect.auth.AuthController.RegisterRequest;
import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.AuthProvider;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import com.farmconnect.user.UserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class AuthService {
    private final UserAccountRepository users;
    private final FarmerProfileRepository farmers;
    private final JdbcTemplate jdbc;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordResetTokenRepository passwordResetTokens;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final GoogleIdentityTokenVerifier googleVerifier;
    private final PiiCipher piiCipher;
    private final Duration refreshExpiration;
    private final Duration passwordResetExpiration;
    private static final long MAX_PASSWORD_RESET_REQUESTS_PER_HOUR = 5;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            UserAccountRepository users,
            FarmerProfileRepository farmers,
            JdbcTemplate jdbc,
            RefreshTokenRepository refreshTokens,
            PasswordResetTokenRepository passwordResetTokens,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            GoogleIdentityTokenVerifier googleVerifier,
            PiiCipher piiCipher,
            @Value("${farmconnect.jwt.refresh-expiration}") Duration refreshExpiration,
            @Value("${farmconnect.password-reset.expiration}") Duration passwordResetExpiration) {
        this.users = users;
        this.farmers = farmers;
        this.jdbc = jdbc;
        this.refreshTokens = refreshTokens;
        this.passwordResetTokens = passwordResetTokens;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.googleVerifier = googleVerifier;
        this.piiCipher = piiCipher;
        this.refreshExpiration = refreshExpiration;
        this.passwordResetExpiration = passwordResetExpiration;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        validateRegistrationRole(request.role());
        validatePasswordSize(request.password());
        if (users.existsByEmailIgnoreCase(request.email().trim())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists");
        }

        AccountStatus status = statusFor(request.role());
        ConsumerDetails consumer = request.role() == UserRole.CONSUMER
                ? request.consumer()
                : null;
        FarmerDetails farmer = request.role() == UserRole.FARMER
                ? requireFarmer(request.farmer())
                : null;
        String name = request.role() == UserRole.FARMER || request.role() == UserRole.DELIVERY_PARTNER
                ? requireText(request.name(), "Full name is required")
                : displayName(request.name(), request.email());
        String phone = request.role() == UserRole.FARMER || request.role() == UserRole.DELIVERY_PARTNER
                ? requireText(request.phone(), "Phone number is required")
                : nullableTrim(request.phone());

        UserAccount user = users.save(new UserAccount(
                name,
                request.email().trim().toLowerCase(),
                passwordEncoder.encode(request.password()),
                null,
                AuthProvider.LOCAL,
                request.role(),
                status,
                phone,
                consumer == null ? null : consumer.address().trim(),
                consumer == null ? null : consumer.city().trim(),
                consumer != null ? consumer.pincode().trim() : farmer == null ? null : farmer.pincode().trim(),
                false));
        if (farmer != null) {
            farmers.save(toFarmerProfile(user, farmer));
        }
        if (request.role() == UserRole.DELIVERY_PARTNER) {
            ensureDeliveryPartnerProfile(user);
        }
        return response(user);
    }

    public AuthResponse login(LoginRequest request) {
        validatePasswordSize(request.password());
        var authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.email().trim(), request.password()));
        return response((UserAccount) authentication.getPrincipal());
    }

    @Transactional
    public AuthResponse googleLogin(GoogleLoginRequest request) {
        GoogleIdentityTokenVerifier.GoogleIdentity identity = googleVerifier.verify(request.credential());
        UserAccount user = users.findByGoogleId(identity.subject())
                .or(() -> users.findByEmailIgnoreCase(identity.email()))
                .orElse(null);

        if (user == null) {
            if (request.role() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a role before creating an account");
            }
            validateRegistrationRole(request.role());
            ConsumerDetails consumer = request.role() == UserRole.CONSUMER
                    ? request.consumer()
                    : null;
            FarmerDetails farmer = request.role() == UserRole.FARMER
                    ? requireFarmer(request.farmer())
                    : null;
            String phone = request.role() == UserRole.FARMER || request.role() == UserRole.DELIVERY_PARTNER
                    ? requireText(request.phone(), "Phone number is required")
                    : nullableTrim(request.phone());
            AccountStatus status = statusFor(request.role());
            user = users.save(new UserAccount(
                    identity.name(),
                    identity.email().trim().toLowerCase(),
                    null,
                    identity.subject(),
                    AuthProvider.GOOGLE,
                    request.role(),
                    status,
                    phone,
                    consumer == null ? null : consumer.address().trim(),
                    consumer == null ? null : consumer.city().trim(),
                    consumer != null ? consumer.pincode().trim() : farmer == null ? null : farmer.pincode().trim(),
                    true));
            if (farmer != null) {
                farmers.save(toFarmerProfile(user, farmer));
            }
        } else {
            if (request.role() != null && user.getRole() != request.role()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This Google account already uses another role");
            }
            if (user.getGoogleId() != null && !user.getGoogleId().equals(identity.subject())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "This email is linked to another Google account");
            }
            user.setGoogleId(identity.subject());
            user.setProvider(AuthProvider.GOOGLE);
            user.setEmailVerified(true);
        }
        if (user.getRole() == UserRole.DELIVERY_PARTNER) {
            ensureDeliveryPartnerProfile(user);
        }
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account has been suspended");
        }
        return response(user);
    }

    @Transactional
    public AuthResponse refresh(String rawToken) {
        Instant consumedAt = Instant.now();
        String tokenHash = hash(rawToken);
        int consumed = refreshTokens.consumeIfValid(tokenHash, consumedAt);
        if (consumed != 1) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token has expired");
        }
        RefreshToken consumedToken = refreshTokens.findByTokenHash(tokenHash)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token is invalid"));

        UserAccount user = users.findById(consumedToken.getUserId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
        if (!user.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account is not active");
        }
        return response(user);
    }

    @Transactional
    public void logout(String rawToken) {
        refreshTokens.findByTokenHashAndRevokedAtIsNull(hash(rawToken)).ifPresent(RefreshToken::revoke);
    }

    @Transactional
    public PasswordResetRequest forgotPassword(String email) {
        String normalizedEmail = email.trim().toLowerCase();
        UserAccount user = users.findByEmailIgnoreCase(normalizedEmail).orElse(null);
        String resetToken = null;
        if (user != null && user.getStatus() != AccountStatus.SUSPENDED) {
            long recentRequests = passwordResetTokens.countByUserIdAndCreatedAtAfter(
                    user.getId(), Instant.now().minus(Duration.ofHours(1)));
            if (recentRequests >= MAX_PASSWORD_RESET_REQUESTS_PER_HOUR) {
                return new PasswordResetRequest(normalizedEmail, null);
            }
            passwordResetTokens.findAllByUserIdAndUsedAtIsNull(user.getId())
                    .forEach(PasswordResetToken::markUsed);
            byte[] randomToken = new byte[32];
            secureRandom.nextBytes(randomToken);
            resetToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomToken);
            passwordResetTokens.save(new PasswordResetToken(
                    user.getId(),
                    hash(resetToken),
                    Instant.now().plus(passwordResetExpiration)));
        }
        return new PasswordResetRequest(normalizedEmail, resetToken);
    }

    @Transactional
    public String resetPassword(String rawToken, String password) {
        validatePasswordSize(password);
        PasswordResetToken resetToken = passwordResetTokens
                .findByTokenHashAndUsedAtIsNull(hash(rawToken))
                .orElseThrow(() -> invalidResetToken());
        if (!resetToken.getExpiresAt().isAfter(Instant.now())) {
            resetToken.markUsed();
            throw invalidResetToken();
        }
        UserAccount user = users.findById(resetToken.getUserId())
                .orElseThrow(() -> invalidResetToken());
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This account has been suspended");
        }
        user.setPasswordHash(passwordEncoder.encode(password));
        resetToken.markUsed();
        refreshTokens.findAllByUserIdAndRevokedAtIsNull(user.getId())
                .forEach(RefreshToken::revoke);
        return user.getEmail();
    }

    @Transactional
    public void invalidatePasswordResetToken(String rawToken) {
        passwordResetTokens.findByTokenHashAndUsedAtIsNull(hash(rawToken))
                .ifPresent(PasswordResetToken::markUsed);
    }

    private AuthResponse response(UserAccount user) {
        if (!user.isEnabled()) {
            return new AuthResponse(
                    null, null, user.getRole().name(), user.getStatus().name(), user.getName(), user.isEmailVerified());
        }
        byte[] randomToken = new byte[48];
        secureRandom.nextBytes(randomToken);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomToken);
        refreshTokens.save(new RefreshToken(
                user.getId(),
                hash(refreshToken),
                Instant.now().plus(refreshExpiration)));
        return new AuthResponse(
                jwtService.issueToken(user),
                refreshToken,
                user.getRole().name(),
                user.getStatus().name(),
                user.getName(),
                user.isEmailVerified());
    }

    private FarmerProfile toFarmerProfile(UserAccount user, FarmerDetails details) {
        return new FarmerProfile(
                user.getId(),
                piiCipher.encrypt(details.aadhaarNumber()),
                details.aadhaarNumber().substring(details.aadhaarNumber().length() - 4),
                details.farmLicense(),
                details.farmName().trim(),
                details.farmAddress().trim(),
                details.village().trim(),
                details.district().trim(),
                details.state().trim(),
                details.pincode().trim(),
                details.farmSize(),
                details.primaryCrops().trim());
    }

    private void ensureDeliveryPartnerProfile(UserAccount user) {
        users.flush();
        jdbc.update("""
                INSERT INTO delivery_partner_profiles (user_id)
                VALUES (?)
                ON CONFLICT (user_id) DO NOTHING
                """, user.getId());
    }

    private void validateRegistrationRole(UserRole role) {
        if (role != UserRole.CONSUMER && role != UserRole.FARMER && role != UserRole.DELIVERY_PARTNER) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "This account role cannot be registered publicly");
        }
    }

    private void validatePasswordSize(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must not exceed 72 UTF-8 bytes");
        }
    }

    private ResponseStatusException invalidResetToken() {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "The password reset link is invalid or has expired");
    }

    public record PasswordResetRequest(String email, String resetToken) {
    }

    private AccountStatus statusFor(UserRole role) {
        return role == UserRole.FARMER || role == UserRole.DELIVERY_PARTNER
                ? AccountStatus.PENDING_APPROVAL : AccountStatus.ACTIVE;
    }

    private String requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
        }
        return value.trim();
    }

    private String displayName(String name, String email) {
        if (name != null && !name.isBlank()) {
            return name.trim();
        }
        return email.substring(0, email.indexOf('@')).trim();
    }

    private String nullableTrim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private FarmerDetails requireFarmer(FarmerDetails details) {
        if (details == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Farmer onboarding details are required");
        }
        return details;
    }

    private String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
        }
    }
}
