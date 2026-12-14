package com.farmconnect.orders;

import com.farmconnect.delivery.DeliveryDispatchService;
import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orderService;
    private final DeliveryDispatchService deliveries;

    public OrderController(OrderService orderService, DeliveryDispatchService deliveries) {
        this.orderService = orderService;
        this.deliveries = deliveries;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderService.OrderResponse place(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody OrderService.OrderRequest request) {
        return orderService.place(user, request);
    }

    @GetMapping
    public List<OrderService.OrderResponse> myOrders(@AuthenticationPrincipal UserAccount user) {
        return orderService.consumerOrders(user);
    }

    @GetMapping("/{id}")
    public OrderService.ConsumerOrderDetails details(
            @AuthenticationPrincipal UserAccount user, @PathVariable UUID id) {
        return orderService.consumerOrderDetails(user, id);
    }

    @GetMapping("/{id}/tracking")
    public DeliveryDispatchService.TrackingResponse tracking(
            @AuthenticationPrincipal UserAccount user, @PathVariable UUID id) {
        return deliveries.consumerTracking(user, id);
    }
}
