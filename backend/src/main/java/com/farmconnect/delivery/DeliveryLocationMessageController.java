package com.farmconnect.delivery;

import jakarta.validation.Valid;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.UUID;

@Controller
public class DeliveryLocationMessageController {
    private final DeliveryDispatchService deliveries;

    public DeliveryLocationMessageController(DeliveryDispatchService deliveries) {
        this.deliveries = deliveries;
    }

    @MessageMapping("/delivery.location")
    public void updateLocation(
            @Valid @Payload DeliveryDispatchService.LocationUpdate location,
            Principal principal) {
        deliveries.updateLocation(UUID.fromString(principal.getName()), location);
    }
}
