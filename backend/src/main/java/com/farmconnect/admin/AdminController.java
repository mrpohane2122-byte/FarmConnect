package com.farmconnect.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/farmers")
public class AdminController {
    private final FarmerApprovalService farmerApprovalService;

    public AdminController(FarmerApprovalService farmerApprovalService) {
        this.farmerApprovalService = farmerApprovalService;
    }

    @GetMapping("/pending")
    public List<FarmerApprovalService.FarmerApplication> pendingApplications() {
        return farmerApprovalService.pendingApplications();
    }

    @PatchMapping("/{id}/approve")
    public FarmerApprovalService.FarmerApplication approve(@PathVariable UUID id) {
        return farmerApprovalService.approve(id);
    }

    @PatchMapping("/{id}/suspend")
    public FarmerApprovalService.FarmerApplication suspend(@PathVariable UUID id) {
        return farmerApprovalService.suspend(id);
    }
}
