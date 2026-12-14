package com.farmconnect.realtime;

import com.farmconnect.notifications.PushNotificationService;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
public class RealtimeEventPublisher {
    private final SimpMessagingTemplate messaging;
    private final PushNotificationService push;

    public RealtimeEventPublisher(SimpMessagingTemplate messaging, PushNotificationService push) {
        this.messaging = messaging;
        this.push = push;
    }

    public void notification(UUID userId, UUID orderId, String title, String message) {
        Map<String, Object> event = Map.of(
                "type", "NOTIFICATION",
                "orderId", orderId == null ? "" : orderId.toString(),
                "title", title,
                "message", message,
                "createdAt", Instant.now().toString());
        afterCommit(() -> {
            messaging.convertAndSendToUser(userId.toString(), "/queue/notifications", event);
            push.sendToUser(userId, title, message, orderId);
        });
        if (orderId != null) {
            order(orderId, Map.of(
                    "type", "ORDER_UPDATE",
                    "orderId", orderId.toString(),
                    "title", title,
                    "message", message,
                    "createdAt", Instant.now().toString()));
        }
    }

    public void order(UUID orderId, Map<String, Object> event) {
        afterCommit(() -> {
            messaging.convertAndSend("/topic/order." + orderId, event);
            messaging.convertAndSend("/topic/admin/control-tower", event);
        });
    }

    public void location(UUID orderId, Map<String, Object> event) {
        afterCommit(() -> messaging.convertAndSend("/topic/order." + orderId + ".location", event));
    }

    public void adminEvent(Map<String, Object> event) {
        afterCommit(() -> messaging.convertAndSend("/topic/admin/control-tower", event));
    }

    public void deliveryOffer(UUID partnerId, Map<String, Object> event) {
        afterCommit(() -> messaging.convertAndSendToUser(
                partnerId.toString(), "/queue/delivery-offers", event));
    }

    public void partnerAvailability(UUID partnerId, Map<String, Object> event) {
        afterCommit(() -> {
            messaging.convertAndSendToUser(partnerId.toString(), "/queue/availability", event);
            messaging.convertAndSend("/topic/admin/control-tower", event);
        });
    }

    private void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
