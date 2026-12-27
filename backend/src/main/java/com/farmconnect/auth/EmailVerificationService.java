package com.farmconnect.auth;

import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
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
public class EmailVerificationService {
    private static final long MAX_REQUESTS_PER_HOUR = 5;

    private final UserAccountRepository users;
    private final EmailVerificationTokenRepository tokens;
    private final PasswordResetEmailService email;
    private final Duration expiration;
    private final SecureRandom secureRandom = new SecureRandom();

    public EmailVerificationService(
            UserAccountRepository users,
            EmailVerificationTokenRepository tokens,
            PasswordResetEmailService email,
            @Value("${farmconnect.email-verification.expiration:PT24H}") Duration expiration) {
        this.users = users;
        this.tokens = tokens;
        this.email = email;
        this.expiration = expiration;
    }

    @Transactional
    public void requestVerification(String address) {
        users.findByEmailIgnoreCase(address.trim().toLowerCase())
                .filter(user -> !user.isEmailVerified() && user.getStatus() != AccountStatus.SUSPENDED)
                .ifPresent(this::sendVerification);
    }

    @Transactional
    public VerificationResult verify(String rawToken) {
        EmailVerificationToken token = tokens.findByTokenHashAndUsedAtIsNull(hash(rawToken))
                .orElseThrow(this::invalidToken);
        if (!token.getExpiresAt().isAfter(Instant.now())) {
            token.markUsed();
            throw invalidToken();
        }
        UserAccount user = users.findById(token.getUserId()).orElseThrow(this::invalidToken);
        if (user.getStatus() == AccountStatus.SUSPENDED) {
            token.markUsed();
            throw invalidToken();
        }
        user.setEmailVerified(true);
        token.markUsed();
        return new VerificationResult(user.getRole().name(), user.getStatus().name());
    }

    @Transactional
    public void sendVerification(UserAccount user) {
        if (user.isEmailVerified() || user.getStatus() == AccountStatus.SUSPENDED) {
            return;
        }
        long recentRequests = tokens.countByUserIdAndCreatedAtAfter(
                user.getId(), Instant.now().minus(Duration.ofHours(1)));
        if (recentRequests >= MAX_REQUESTS_PER_HOUR) {
            return;
        }
        tokens.findAllByUserIdAndUsedAtIsNull(user.getId()).forEach(EmailVerificationToken::markUsed);
        byte[] randomToken = new byte[32];
        secureRandom.nextBytes(randomToken);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(randomToken);
        tokens.save(new EmailVerificationToken(user.getId(), hash(rawToken), Instant.now().plus(expiration)));
        if (!email.sendVerificationLink(user.getEmail(), rawToken)) {
            tokens.findByTokenHashAndUsedAtIsNull(hash(rawToken)).ifPresent(EmailVerificationToken::markUsed);
        }
    }

    private ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "The email verification link is invalid or has expired");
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

    public record VerificationResult(String role, String status) {
    }
}
