package com.farmconnect.notifications;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class PushNotificationServiceTest {
    private final PushNotificationService service = new PushNotificationService(
            mock(JdbcTemplate.class),
            new ObjectMapper(),
            "",
            "",
            "mailto:support@farmconnect.local");

    @Test
    void rejectsLoopbackPushEndpoints() {
        PushNotificationService.PushSubscriptionRequest request =
                new PushNotificationService.PushSubscriptionRequest(
                        "https://127.0.0.1/push",
                        "p256dh-value",
                        "auth-value");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.saveSubscription(UUID.randomUUID(), request));

        assertEquals(400, exception.getStatusCode().value());
    }

    @Test
    void rejectsUnapprovedPushEndpointHosts() {
        PushNotificationService.PushSubscriptionRequest request =
                new PushNotificationService.PushSubscriptionRequest(
                        "https://example.com/push",
                        "p256dh-value",
                        "auth-value");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.saveSubscription(UUID.randomUUID(), request));

        assertEquals(400, exception.getStatusCode().value());
    }
}
