package com.farmconnect.orders;

import com.farmconnect.user.UserAccount;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationService {
    private final JdbcTemplate jdbc;

    public NotificationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> list(UserAccount user) {
        return jdbc.query("""
                SELECT id, order_id, title, message, read_status, created_at
                FROM notifications
                WHERE user_id = ?
                ORDER BY created_at DESC
                LIMIT 100
                """, (result, row) -> new NotificationResponse(
                result.getObject("id", UUID.class),
                result.getObject("order_id", UUID.class),
                result.getString("title"),
                result.getString("message"),
                result.getBoolean("read_status"),
                result.getTimestamp("created_at").toInstant()), user.getId());
    }

    @Transactional
    public void markRead(UserAccount user, UUID notificationId) {
        int updated = jdbc.update("""
                UPDATE notifications
                SET read_status = TRUE
                WHERE id = ? AND user_id = ?
                """, notificationId, user.getId());
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found");
        }
    }

    @Transactional
    public void markAllRead(UserAccount user) {
        jdbc.update("UPDATE notifications SET read_status = TRUE WHERE user_id = ?", user.getId());
    }

    public record NotificationResponse(
            UUID id,
            UUID orderId,
            String title,
            String message,
            boolean read,
            Instant createdAt) {
    }
}
