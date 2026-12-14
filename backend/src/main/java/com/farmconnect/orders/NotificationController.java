package com.farmconnect.orders;

import com.farmconnect.notifications.PushNotificationService;
import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService notifications;
    private final PushNotificationService push;

    public NotificationController(NotificationService notifications, PushNotificationService push) {
        this.notifications = notifications;
        this.push = push;
    }

    @GetMapping
    public List<NotificationService.NotificationResponse> list(@AuthenticationPrincipal UserAccount user) {
        return notifications.list(user);
    }

    @PatchMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal UserAccount user, @PathVariable UUID id) {
        notifications.markRead(user, id);
    }

    @PatchMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead(@AuthenticationPrincipal UserAccount user) {
        notifications.markAllRead(user);
    }

    @GetMapping("/push/vapid-key")
    public VapidKey vapidKey() {
        return new VapidKey(push.vapidPublicKey());
    }

    @PutMapping("/push-subscriptions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void savePushSubscription(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody PushNotificationService.PushSubscriptionRequest request) {
        push.saveSubscription(user.getId(), request);
    }

    @DeleteMapping("/push-subscriptions")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePushSubscription(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody PushSubscriptionEndpoint request) {
        push.removeSubscription(user.getId(), request.endpoint());
    }

    public record VapidKey(String publicKey) {
    }

    public record PushSubscriptionEndpoint(
            @jakarta.validation.constraints.NotBlank
            @jakarta.validation.constraints.Size(max = 4096) String endpoint) {
    }
}
