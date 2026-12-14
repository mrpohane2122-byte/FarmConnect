package com.farmconnect.orders;

import com.farmconnect.delivery.DeliveryDispatchService;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.orders.OrderService.DeliveryTimeSlot;
import com.farmconnect.orders.OrderService.OrderItemRequest;
import com.farmconnect.orders.OrderService.OrderRequest;
import com.farmconnect.realtime.RealtimeEventPublisher;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.AuthProvider;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private FarmerProfileRepository farmers;

    @Mock
    private DeliveryDispatchService deliveries;

    @Mock
    private RealtimeEventPublisher events;

    private OrderService orders;

    @BeforeEach
    void setUp() {
        orders = new OrderService(jdbc, farmers, deliveries, events);
    }

    @Test
    void rejectsDeliveryDatesInThePastBeforeReadingProducts() {
        OrderRequest request = new OrderRequest(
                "12 Farm Road, Pune",
                LocalDate.now().minusDays(1),
                DeliveryTimeSlot.MORNING,
                List.of(new OrderItemRequest(UUID.randomUUID(), 1)),
                null,
                null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> orders.place(activeConsumer(), request));

        assertEquals(400, exception.getStatusCode().value());
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsIncompleteScheduledDeliverySelection() {
        OrderRequest request = new OrderRequest(
                "12 Farm Road, Pune",
                null,
                DeliveryTimeSlot.EVENING,
                List.of(new OrderItemRequest(UUID.randomUUID(), 1)),
                null,
                null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> orders.place(activeConsumer(), request));

        assertEquals(400, exception.getStatusCode().value());
        verifyNoInteractions(jdbc);
    }

    private UserAccount activeConsumer() {
        return new UserAccount(
                "Asha Rao",
                "asha@example.com",
                "password-hash",
                null,
                AuthProvider.LOCAL,
                UserRole.CONSUMER,
                AccountStatus.ACTIVE,
                null,
                null,
                null,
                null);
    }
}
