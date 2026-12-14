package com.farmconnect.admin;

import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@Service
public class FarmerApprovalService {
    private final FarmerProfileRepository farmers;
    private final UserAccountRepository users;

    public FarmerApprovalService(FarmerProfileRepository farmers, UserAccountRepository users) {
        this.farmers = farmers;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<FarmerApplication> pendingApplications() {
        return farmers.findByApprovalStatusOrderByFarmNameAsc("PENDING").stream()
                .map(this::toApplication)
                .toList();
    }

    @Transactional
    public FarmerApplication approve(UUID farmerId) {
        FarmerProfile farmer = findFarmer(farmerId);
        if (!"PENDING".equals(farmer.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only pending applications can be approved");
        }
        UserAccount user = findUser(farmer);
        farmer.setApprovalStatus("ACTIVE");
        user.setStatus(AccountStatus.ACTIVE);
        return toApplication(farmer);
    }

    @Transactional
    public FarmerApplication suspend(UUID farmerId) {
        FarmerProfile farmer = findFarmer(farmerId);
        UserAccount user = findUser(farmer);
        farmer.setApprovalStatus("SUSPENDED");
        user.setStatus(AccountStatus.SUSPENDED);
        return toApplication(farmer);
    }

    private FarmerProfile findFarmer(UUID farmerId) {
        return farmers.findById(farmerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Farmer application not found"));
    }

    private UserAccount findUser(FarmerProfile farmer) {
        return users.findById(farmer.getUserId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Farmer account not found"));
    }

    private FarmerApplication toApplication(FarmerProfile farmer) {
        UserAccount user = findUser(farmer);
        String lastFour = farmer.getAadhaarLastFour();
        String maskedAadhaar = lastFour == null || lastFour.length() < 4
                ? "****"
                : "****" + lastFour;
        return new FarmerApplication(
                farmer.getId(),
                farmer.getFarmName(),
                user.getName(),
                user.getEmail(),
                farmer.getDistrict(),
                farmer.getState(),
                farmer.getApprovalStatus(),
                maskedAadhaar);
    }

    public record FarmerApplication(
            UUID id,
            String farmName,
            String farmerName,
            String email,
            String district,
            String state,
            String approvalStatus,
            String maskedAadhaar) {
    }
}
