package com.farmconnect.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

class SecuritySecretsValidatorTest {
    @Test
    void productionRequiresJwtAndPiiSecrets() {
        assertThrows(IllegalStateException.class,
                () -> new SecuritySecretsValidator("production", "", "12345678901234567890123456789012").validate());
    }

    @Test
    void rejectsTheSameJwtAndPiiSecret() {
        String secret = "shared-secret-that-is-at-least-32-bytes";
        assertThrows(IllegalStateException.class,
                () -> new SecuritySecretsValidator("production", secret, secret).validate());
    }

    @Test
    void acceptsSeparateProductionSecrets() {
        new SecuritySecretsValidator(
                "production",
                "jwt-secret-that-is-at-least-32-bytes-long",
                "pii-secret-that-is-at-least-32-bytes-long").validate();
    }
}
