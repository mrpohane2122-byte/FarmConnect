package com.farmconnect.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PiiCipherTest {
    @Test
    void encryptsIdentityDataWithAUniqueAuthenticatedCiphertext() {
        PiiCipher cipher = new PiiCipher("a-separate-test-key-with-at-least-32-bytes");
        String first = cipher.encrypt("123456789012");
        String second = cipher.encrypt("123456789012");

        assertTrue(first.startsWith("v1:"));
        assertFalse(first.contains("123456789012"));
        assertNotEquals(first, second);
    }
}
