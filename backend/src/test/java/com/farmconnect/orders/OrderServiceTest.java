package com.farmconnect.orders;

import com.farmconnect.delivery.DeliveryCoverageService;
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
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
        orders = new OrderService(
                jdbc, farmers, deliveries, new DeliveryCoverageService(50), events);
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

    @Test
    void rejectsAQuantityAboveTheAvailableStock() {
        UUID productId = UUID.randomUUID();
        whenLockedProduct(productId, 1);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> orders.place(activeConsumer(), orderRequest(productId, 2)));

        assertEquals(409, exception.getStatusCode().value());
        assertEquals("Fresh Tomatoes has only 1 available", exception.getReason());
        verifyNoOrderInsert();
    }

    @Test
    void rejectsAnOrderWhenTheAtomicStockUpdateCannotReserveStock() {
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID farmerOrderId = UUID.randomUUID();
        whenLockedProduct(productId, 1);
        whenPlacedOrder(orderId, "ORD-010020");
        whenFarmerOrderId(farmerOrderId);
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            return sql.contains("UPDATE products") && sql.contains("stock_quantity >= ?") ? 0 : 1;
        }).when(jdbc).update(anyString(), any(Object[].class));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> orders.place(activeConsumer(), orderRequest(productId, 1)));

        assertEquals(409, exception.getStatusCode().value());
        assertEquals("Fresh Tomatoes no longer has enough available quantity", exception.getReason());
    }

    @Test
    void allowsAConsumerToPlaceSeparateOrdersMoreThanOnce() {
        UUID productId = UUID.randomUUID();
        UUID firstOrderId = UUID.randomUUID();
        UUID secondOrderId = UUID.randomUUID();
        UUID firstFarmerOrderId = UUID.randomUUID();
        UUID secondFarmerOrderId = UUID.randomUUID();
        UUID farmerUserId = UUID.randomUUID();
        whenLockedProduct(productId, 10);
        when(jdbc.queryForObject(
                anyString(), ArgumentMatchers.<RowMapper<OrderService.PlacedOrder>>any(),
                any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(
                        new OrderService.PlacedOrder(firstOrderId, "ORD-010020"),
                        new OrderService.PlacedOrder(secondOrderId, "ORD-010021"));
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(UUID.class), any(UUID.class)))
                .thenReturn(firstFarmerOrderId, secondFarmerOrderId);
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(UUID.class)))
                .thenReturn(farmerUserId);
        doReturn(1).when(jdbc).update(anyString(), any(Object[].class));

        OrderService.OrderResponse first = orders.place(activeConsumer(), orderRequest(productId, 1));
        OrderService.OrderResponse second = orders.place(activeConsumer(), orderRequest(productId, 1));

        assertNotEquals(first.id(), second.id());
        verify(jdbc, times(2)).query(
                anyString(), ArgumentMatchers.<RowMapper<OrderService.LockedProduct>>any(), eq(productId));
    }

    @Test
    void rejectsItemsFromAFarmOutsideTheDeliveryRadius() {
        UUID productId = UUID.randomUUID();
        whenLockedProduct(productId, 10, 28.6139, 77.2090);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> orders.place(activeConsumer(), orderRequest(productId, 1)));

        assertEquals(409, exception.getStatusCode().value());
        assertTrue(exception.getReason().contains("Fresh Tomatoes"));
        verifyNoOrderInsert();
    }

    @Test
    void rejectsItemsWhenTheFarmHasNoCoordinates() {
        UUID productId = UUID.randomUUID();
        whenLockedProduct(productId, 10, null, null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> orders.place(activeConsumer(), orderRequest(productId, 1)));

        assertEquals(409, exception.getStatusCode().value());
        verifyNoOrderInsert();
    }

    private void whenLockedProduct(UUID productId, int stockQuantity) {
        whenLockedProduct(productId, stockQuantity, 18.5300, 73.8600);
    }

    private void whenLockedProduct(UUID productId, int stockQuantity, Double farmLatitude, Double farmLongitude) {
        when(jdbc.query(
                anyString(), ArgumentMatchers.<RowMapper<OrderService.LockedProduct>>any(), eq(productId)))
                .thenReturn(List.of(new OrderService.LockedProduct(
                        productId, UUID.randomUUID(), UUID.randomUUID(), "Fresh Tomatoes",
                        BigDecimal.valueOf(25), stockQuantity, 0, farmLatitude, farmLongitude)));
    }

    private void whenPlacedOrder(UUID orderId, String orderNumber) {
        when(jdbc.queryForObject(
                anyString(), ArgumentMatchers.<RowMapper<OrderService.PlacedOrder>>any(),
                any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new OrderService.PlacedOrder(orderId, orderNumber));
    }

    private void whenFarmerOrderId(UUID farmerOrderId) {
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(UUID.class), any(UUID.class)))
                .thenReturn(farmerOrderId);
    }

    private void whenFarmerUserId(UUID farmerUserId) {
        when(jdbc.queryForObject(anyString(), eq(UUID.class), any(UUID.class)))
                .thenReturn(farmerUserId);
    }

    private void verifyNoOrderInsert() {
        verify(jdbc, times(0)).queryForObject(
                anyString(), ArgumentMatchers.<RowMapper<OrderService.PlacedOrder>>any(),
                any(), any(), any(), any(), any(), any(), any(), any());
    }

    private OrderRequest orderRequest(UUID productId, int quantity) {
        return new OrderRequest(
                "12 Farm Road, Pune",
                null,
                null,
                List.of(new OrderItemRequest(productId, quantity)),
                18.5204,
                73.8567);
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
