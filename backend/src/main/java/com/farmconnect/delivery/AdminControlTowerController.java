package com.farmconnect.delivery;

import com.farmconnect.user.UserAccount;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/control-tower")
public class AdminControlTowerController {
    private final DeliveryDispatchService deliveries;

    public AdminControlTowerController(DeliveryDispatchService deliveries) {
        this.deliveries = deliveries;
    }

    @GetMapping
    public DeliveryDispatchService.ControlTowerSnapshot snapshot(
            @AuthenticationPrincipal UserAccount admin) {
        return deliveries.controlTower(admin);
    }
}
