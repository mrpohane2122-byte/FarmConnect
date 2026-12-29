package com.farmconnect.auth;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

@Component
public class SecuritySecretsValidator {
    private final String profiles;
    private final String jwtSecret;
    private final String piiSecret;

    public SecuritySecretsValidator(
            @Value("${spring.profiles.active:local}") String profiles,
            @Value("${farmconnect.jwt.secret:}") String jwtSecret,
            @Value("${farmconnect.pii-encryption-key:}") String piiSecret) {
        this.profiles = profiles;
        this.jwtSecret = jwtSecret;
        this.piiSecret = piiSecret;
    }

    @PostConstruct
    void validate() {
        boolean production = Arrays.stream(profiles.split(","))
                .map(String::trim)
                .anyMatch(profile -> profile.equalsIgnoreCase("production")
                        || profile.equalsIgnoreCase("prod"));
        if (production) {
            requireSecret("FARMCONNECT_JWT_SECRET", jwtSecret);
            requireSecret("FARMCONNECT_PII_ENCRYPTION_KEY", piiSecret);
        }
        if (jwtSecret != null && piiSecret != null
                && jwtSecret.equals(piiSecret)) {
            throw new IllegalStateException(
                    "FARMCONNECT_JWT_SECRET and FARMCONNECT_PII_ENCRYPTION_KEY must be different");
        }
    }

    private void requireSecret(String name, String value) {
        if (value == null || value.isBlank()
                || value.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(name + " must contain at least 32 bytes");
        }
    }
}
