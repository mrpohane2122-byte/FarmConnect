package com.farmconnect.realtime;

import io.jsonwebtoken.JwtException;
import com.farmconnect.auth.JwtService;
import com.farmconnect.user.UserAccount;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class StompAuthenticationInterceptor implements ChannelInterceptor {
    private static final Pattern ORDER_TOPIC = Pattern.compile("^/topic/order\\.([0-9a-fA-F-]{36})(?:\\.location)?$");

    private final JwtService jwtService;
    private final UserDetailsService users;
    private final JdbcTemplate jdbc;

    public StompAuthenticationInterceptor(JwtService jwtService, UserDetailsService users, JdbcTemplate jdbc) {
        this.jwtService = jwtService;
        this.users = users;
        this.jdbc = jdbc;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            throw new AccessDeniedException("Invalid WebSocket frame");
        }

        if (StompCommand.CONNECT.equals(accessor.getCommand())) {
            authenticate(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
            authorizeSubscription(accessor);
        } else if (StompCommand.SEND.equals(accessor.getCommand())) {
            authorizeSend(accessor);
        }
        return message;
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith("Bearer ")) {
            throw new AccessDeniedException("A bearer token is required for WebSocket connections");
        }
        try {
            String email = jwtService.extractUsername(header.substring(7));
            Object details = users.loadUserByUsername(email);
            if (!(details instanceof UserAccount user)
                    || !user.isEnabled()
                    || !jwtService.isTokenValid(header.substring(7), user)) {
                throw new AccessDeniedException("The WebSocket account is not active");
            }
            WsPrincipal principal = new WsPrincipal(user.getId(), user.getEmail());
            accessor.setUser(new UsernamePasswordAuthenticationToken(
                    principal, null, user.getAuthorities()));
        } catch (JwtException | UsernameNotFoundException | IllegalArgumentException exception) {
            throw new AccessDeniedException("The WebSocket token is invalid");
        }
    }

    private void authorizeSubscription(StompHeaderAccessor accessor) {
        WsPrincipal principal = requirePrincipal(accessor);
        String destination = accessor.getDestination();
        if (destination == null) {
            throw new AccessDeniedException("Subscription destination is required");
        }
        if (destination.startsWith("/user/queue/")) {
            return;
        }
        if (destination.startsWith("/topic/admin/")) {
            requireRole(accessor, "ADMIN");
            return;
        }
        if (destination.equals("/topic/delivery-partners/online")) {
            requireRole(accessor, "ADMIN");
            return;
        }

        Matcher orderTopic = ORDER_TOPIC.matcher(destination);
        if (orderTopic.matches()) {
            UUID orderId = UUID.fromString(orderTopic.group(1));
            if (canViewOrder(principal.userId(), role(accessor), orderId)) {
                return;
            }
        }
        throw new AccessDeniedException("Not authorized to subscribe to this topic");
    }

    private void authorizeSend(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null || !destination.startsWith("/app/")) {
            throw new AccessDeniedException("Clients may only send to application destinations");
        }
        if (destination.equals("/app/delivery.location") || destination.equals("/app/delivery.availability")) {
            requireRole(accessor, "DELIVERY_PARTNER");
            return;
        }
        throw new AccessDeniedException("Not authorized to send to this application destination");
    }

    private boolean canViewOrder(UUID userId, String role, UUID orderId) {
        if ("ADMIN".equals(role)) {
            return true;
        }
        String sql = switch (role) {
            case "CONSUMER" -> "SELECT EXISTS(SELECT 1 FROM orders WHERE id = ? AND user_id = ?)";
            case "FARMER" -> """
                    SELECT EXISTS(
                        SELECT 1 FROM farmer_orders fo
                        JOIN order_items oi ON oi.id = fo.order_item_id
                        JOIN farmers f ON f.id = fo.farmer_id
                        WHERE oi.order_id = ? AND f.user_id = ?
                    )
                    """;
            case "DELIVERY_PARTNER" -> """
                    SELECT EXISTS(
                        SELECT 1 FROM delivery_jobs dj
                        JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                        JOIN order_items oi ON oi.id = fo.order_item_id
                        WHERE oi.order_id = ? AND dj.partner_id = ?
                    )
                    """;
            default -> null;
        };
        return sql != null && Boolean.TRUE.equals(jdbc.queryForObject(sql, Boolean.class, orderId, userId));
    }

    private void requireRole(StompHeaderAccessor accessor, String expectedRole) {
        Authentication authentication = authentication(accessor);
        boolean allowed = authentication != null
                && authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + expectedRole));
        if (!allowed) {
            throw new AccessDeniedException("This WebSocket action requires " + expectedRole);
        }
    }

    private String role(StompHeaderAccessor accessor) {
        Authentication authentication = authentication(accessor);
        if (authentication == null) {
            return "";
        }
        return authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .filter(authority -> authority.startsWith("ROLE_"))
                .map(authority -> authority.substring(5))
                .findFirst()
                .orElse("");
    }

    private WsPrincipal requirePrincipal(StompHeaderAccessor accessor) {
        Authentication authentication = authentication(accessor);
        if (authentication == null || !(authentication.getPrincipal() instanceof WsPrincipal principal)) {
            throw new AccessDeniedException("Authentication is required");
        }
        return principal;
    }

    private Authentication authentication(StompHeaderAccessor accessor) {
        return accessor.getUser() instanceof Authentication authentication ? authentication : null;
    }
}
