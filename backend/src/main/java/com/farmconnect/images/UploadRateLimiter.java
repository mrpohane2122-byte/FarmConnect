package com.farmconnect.images;

import org.springframework.stereotype.Component;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class UploadRateLimiter {
    private static final int MAX_UPLOADS = 10;
    private static final long WINDOW_SECONDS = 60;
    private final ConcurrentHashMap<UUID, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public void check(UUID userId) {
        Instant cutoff = Instant.now().minusSeconds(WINDOW_SECONDS);
        Deque<Instant> timestamps = attempts.computeIfAbsent(userId, ignored -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peek().isBefore(cutoff)) {
                timestamps.poll();
            }
            if (timestamps.size() >= MAX_UPLOADS) {
                throw new IllegalStateException("Upload rate limit exceeded. Please try again shortly.");
            }
            timestamps.add(Instant.now());
        }
    }

    @Scheduled(fixedDelay = 60_000)
    void cleanupExpiredAttempts() {
        Instant cutoff = Instant.now().minusSeconds(WINDOW_SECONDS);
        attempts.forEach((userId, timestamps) -> {
            synchronized (timestamps) {
                while (!timestamps.isEmpty() && timestamps.peek().isBefore(cutoff)) {
                    timestamps.poll();
                }
                if (timestamps.isEmpty()) {
                    attempts.remove(userId, timestamps);
                }
            }
        });
    }
}
