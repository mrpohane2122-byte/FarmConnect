package com.farmconnect.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/delivery-partners")
public class AdminDeliveryPartnerController {
    private final DeliveryPartnerApprovalService approvals;

    public AdminDeliveryPartnerController(DeliveryPartnerApprovalService approvals) {
        this.approvals = approvals;
    }

    @GetMapping("/pending")
    public List<DeliveryPartnerApprovalService.DeliveryPartnerApplication> pending() {
        return approvals.pendingApplications();
    }

    @PatchMapping("/{id}/approve")
    public DeliveryPartnerApprovalService.DeliveryPartnerApplication approve(@PathVariable UUID id) {
        return approvals.approve(id);
    }
}
