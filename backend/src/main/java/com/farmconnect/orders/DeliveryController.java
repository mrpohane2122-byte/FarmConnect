package com.farmconnect.orders;

import com.farmconnect.delivery.DeliveryDispatchService;
import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/delivery/jobs")
public class DeliveryController {
    private final OrderService orders;
    private final DeliveryDispatchService deliveries;

    public DeliveryController(OrderService orders, DeliveryDispatchService deliveries) {
        this.orders = orders;
        this.deliveries = deliveries;
    }

    @GetMapping("/available")
    public List<OrderService.DeliveryJobResponse> available(@AuthenticationPrincipal UserAccount user) {
        return orders.availableDeliveryJobs(user);
    }

    @GetMapping("/mine")
    public List<OrderService.DeliveryJobResponse> mine(@AuthenticationPrincipal UserAccount user) {
        return orders.deliveryPartnerJobs(user);
    }

    @org.springframework.web.bind.annotation.PostMapping("/{farmerOrderId}/claim")
    public OrderService.DeliveryJobResponse claim(
            @AuthenticationPrincipal UserAccount user, @PathVariable UUID farmerOrderId) {
        return orders.claimDeliveryJob(user, farmerOrderId);
    }

    @PatchMapping("/{farmerOrderId}")
    public void update(
            @AuthenticationPrincipal UserAccount user,
            @PathVariable UUID farmerOrderId,
            @Valid @RequestBody DeliveryDispatchService.StatusUpdate request) {
        deliveries.advanceStatus(user, farmerOrderId, request);
    }
}
