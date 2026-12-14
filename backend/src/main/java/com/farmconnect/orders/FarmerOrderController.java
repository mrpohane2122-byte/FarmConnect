package com.farmconnect.orders;

import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/farmer/orders")
public class FarmerOrderController {
    private final OrderService orderService;

    public FarmerOrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    public List<OrderService.FarmerOrderResponse> incoming(@AuthenticationPrincipal UserAccount user) {
        return orderService.farmerOrders(user);
    }

    @PatchMapping("/{id}")
    public OrderService.FarmerOrderResponse update(
            @AuthenticationPrincipal UserAccount user,
            @PathVariable UUID id,
            @Valid @RequestBody OrderService.FarmerOrderUpdateRequest request) {
        return orderService.updateFarmerOrder(user, id, request);
    }

    @PatchMapping("/{id}/payment-received")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void paymentReceived(@AuthenticationPrincipal UserAccount user, @PathVariable UUID id) {
        orderService.markPaymentReceived(user, id);
    }

    @GetMapping("/analytics")
    public OrderService.FarmerAnalyticsResponse analytics(@AuthenticationPrincipal UserAccount user) {
        return orderService.farmerAnalytics(user);
    }
}
