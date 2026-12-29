package com.farmconnect.images;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class UploadRateLimiterTest {
    @Test
    void cleanupRemovesInactiveUsers() {
        UploadRateLimiter limiter = new UploadRateLimiter();
        UUID userId = UUID.randomUUID();
        @SuppressWarnings("unchecked")
        ConcurrentHashMap<UUID, Deque<Instant>> attempts =
                (ConcurrentHashMap<UUID, Deque<Instant>>) ReflectionTestUtils
                        .getField(limiter, "attempts");
        Deque<Instant> timestamps = new ArrayDeque<>();
        timestamps.add(Instant.now().minusSeconds(120));
        attempts.put(userId, timestamps);

        limiter.cleanupExpiredAttempts();

        assertTrue(attempts.isEmpty());
    }
}
