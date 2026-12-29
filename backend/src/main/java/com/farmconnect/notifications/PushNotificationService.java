package com.farmconnect.notifications;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.net.URI;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Security;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

@Service
public class PushNotificationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(PushNotificationService.class);

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final String publicKey;
    private final String privateKey;
    private final String subject;
    private PushService pushService;

    public PushNotificationService(
            JdbcTemplate jdbc,
            ObjectMapper objectMapper,
            @Value("${farmconnect.push.public-key:}") String publicKey,
            @Value("${farmconnect.push.private-key:}") String privateKey,
            @Value("${farmconnect.push.subject:mailto:support@farmconnect.local}") String subject) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.publicKey = publicKey.trim();
        this.privateKey = privateKey.trim();
        this.subject = subject.trim();
    }

    @PostConstruct
    void initialize() {
        if (publicKey.isBlank() || privateKey.isBlank()) {
            LOGGER.warn("Web Push is disabled; configure FARMCONNECT_PUSH_PUBLIC_KEY and FARMCONNECT_PUSH_PRIVATE_KEY.");
            return;
        }
        Security.addProvider(new BouncyCastleProvider());
        try {
            pushService = new PushService(publicKey, privateKey, subject);
            if (!Utils.verifyKeyPair(pushService.getPrivateKey(), pushService.getPublicKey())) {
                throw new IllegalStateException("Configured Web Push VAPID keys do not match");
            }
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Configured Web Push VAPID keys are invalid", exception);
        }
    }

    public String vapidPublicKey() {
        if (pushService == null) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Browser push is not configured on this server");
        }
        return publicKey;
    }

    public void saveSubscription(UUID userId, PushSubscriptionRequest request) {
        URI endpoint;
        try {
            endpoint = URI.create(request.endpoint());
            Base64.getUrlDecoder().decode(request.p256dh());
            Base64.getUrlDecoder().decode(request.auth());
            validatePushEndpoint(endpoint);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The browser push subscription is invalid");
        } catch (UnknownHostException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Push endpoint host could not be resolved");
        }
        if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Push endpoint must use HTTPS");
        }
        jdbc.update("""
                INSERT INTO push_subscriptions (user_id, endpoint, p256dh_key, auth_secret)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (endpoint) DO UPDATE SET
                    user_id = EXCLUDED.user_id,
                    p256dh_key = EXCLUDED.p256dh_key,
                    auth_secret = EXCLUDED.auth_secret,
                    updated_at = CURRENT_TIMESTAMP
                """, userId, endpoint.toString(), request.p256dh(), request.auth());
    }

    public void removeSubscription(UUID userId, String endpoint) {
        jdbc.update("DELETE FROM push_subscriptions WHERE user_id = ? AND endpoint = ?", userId, endpoint);
    }

    public void sendToUser(UUID userId, String title, String message, UUID orderId) {
        if (pushService == null) {
            return;
        }
        List<PushSubscription> subscriptions = jdbc.query("""
                SELECT id, endpoint, p256dh_key, auth_secret
                FROM push_subscriptions WHERE user_id = ?
                """, (result, row) -> new PushSubscription(
                result.getObject("id", UUID.class),
                result.getString("endpoint"),
                result.getString("p256dh_key"),
                result.getString("auth_secret")), userId);
        byte[] payload = serializePayload(title, message, orderId);
        for (PushSubscription subscription : subscriptions) {
            send(subscription, payload);
        }
    }

    private void send(PushSubscription subscription, byte[] payload) {
        try {
            validatePushEndpoint(URI.create(subscription.endpoint()));
            Notification notification = new Notification(
                    subscription.endpoint(),
                    Utils.loadPublicKey(subscription.p256dh()),
                    Base64.getUrlDecoder().decode(subscription.auth()),
                    payload);
            int status = pushService.send(notification).getStatusLine().getStatusCode();
            if (status == 404 || status == 410) {
                jdbc.update("DELETE FROM push_subscriptions WHERE id = ?", subscription.id());
            } else if (status < 200 || status >= 300) {
                LOGGER.error("Push provider rejected a notification with HTTP {}.", status);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOGGER.error("Web Push delivery was interrupted.", exception);
        } catch (UnknownHostException exception) {
            LOGGER.warn("Push subscription host could not be resolved; removing unsafe subscription.");
            jdbc.update("DELETE FROM push_subscriptions WHERE id = ?", subscription.id());
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Removing push subscription with a disallowed endpoint.");
            jdbc.update("DELETE FROM push_subscriptions WHERE id = ?", subscription.id());
        } catch (GeneralSecurityException | IOException | org.jose4j.lang.JoseException | ExecutionException exception) {
            LOGGER.error("Could not deliver a Web Push notification.", exception);
        }
    }

    private void validatePushEndpoint(URI endpoint) throws UnknownHostException {
        if (!"https".equalsIgnoreCase(endpoint.getScheme())
                || endpoint.getHost() == null
                || endpoint.getRawUserInfo() != null
                || (endpoint.getPort() != -1 && endpoint.getPort() != 443)) {
            throw new IllegalArgumentException("Push endpoint must use an approved HTTPS provider");
        }
        String host = endpoint.getHost().toLowerCase(java.util.Locale.ROOT).replaceFirst("\\.$", "");
        if (!isApprovedPushHost(host)) {
            throw new IllegalArgumentException("Push endpoint host is not approved");
        }
        for (InetAddress address : InetAddress.getAllByName(host)) {
            if (isInternalAddress(address)) {
                throw new IllegalArgumentException("Push endpoint resolves to an internal address");
            }
        }
    }

    private boolean isApprovedPushHost(String host) {
        return host.equals("fcm.googleapis.com")
                || host.equals("updates.push.services.mozilla.com")
                || host.equals("push.services.mozilla.com")
                || host.equals("web.push.apple.com")
                || host.endsWith(".notify.windows.com")
                || host.endsWith(".wns.windows.com");
    }

    private boolean isInternalAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            return first == 0
                    || first == 10
                    || first == 127
                    || (first == 169 && second == 254)
                    || (first == 172 && second >= 16 && second <= 31)
                    || (first == 192 && second == 168)
                    || (first == 100 && second >= 64 && second <= 127)
                    || (first == 192 && second == 0)
                    || (first == 198 && (second == 18 || second == 19))
                    || (first >= 224);
        }
        return false;
    }

    private byte[] serializePayload(String title, String message, UUID orderId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        payload.put("body", message);
        payload.put("url", orderId == null ? "/" : "/consumer/orders");
        try {
            return objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize the Web Push payload", exception);
        }
    }

    public record PushSubscriptionRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 4096) String endpoint,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 256) String p256dh,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 256) String auth) {
    }

    private record PushSubscription(UUID id, String endpoint, String p256dh, String auth) {
    }
}
