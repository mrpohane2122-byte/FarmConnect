package com.farmconnect.farmer;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "farmers")
public class FarmerProfile {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true)
    private UUID userId;

    @Column(name = "verification_status", nullable = false, length = 24)
    private String verificationStatus;

    @Column(name = "aadhaar_number", length = 160)
    private String aadhaarNumber;

    @Column(name = "aadhaar_last_four", length = 4)
    private String aadhaarLastFour;

    @Column(name = "farm_license", length = 120)
    private String farmLicense;

    @Column(name = "approval_status", nullable = false, length = 24)
    private String approvalStatus;

    @Column(name = "farm_name", length = 160)
    private String farmName;

    @Column(name = "farm_address", columnDefinition = "text")
    private String farmAddress;

    @Column(length = 120)
    private String village;

    @Column(length = 120)
    private String district;

    @Column(length = 120)
    private String state;

    @Column(length = 16)
    private String pincode;

    @Column(name = "farm_size", precision = 12, scale = 2)
    private BigDecimal farmSize;

    @Column(name = "primary_crops", columnDefinition = "text")
    private String primaryCrops;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FarmerProfile() {
    }

    public FarmerProfile(
            UUID userId,
            String aadhaarNumber,
            String aadhaarLastFour,
            String farmLicense,
            String farmName,
            String farmAddress,
            String village,
            String district,
            String state,
            String pincode,
            BigDecimal farmSize,
            String primaryCrops) {
        this.userId = userId;
        this.verificationStatus = "UNVERIFIED";
        this.approvalStatus = "PENDING";
        this.aadhaarNumber = aadhaarNumber;
        this.aadhaarLastFour = aadhaarLastFour;
        this.farmLicense = farmLicense;
        this.farmName = farmName;
        this.farmAddress = farmAddress;
        this.village = village;
        this.district = district;
        this.state = state;
        this.pincode = pincode;
        this.farmSize = farmSize;
        this.primaryCrops = primaryCrops;
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getFarmName() {
        return farmName;
    }

    public void setFarmName(String farmName) {
        this.farmName = farmName;
    }

    public String getFarmAddress() {
        return farmAddress;
    }

    public void setFarmAddress(String farmAddress) {
        this.farmAddress = farmAddress;
    }

    public String getVillage() {
        return village;
    }

    public void setVillage(String village) {
        this.village = village;
    }

    public String getDistrict() {
        return district;
    }

    public void setDistrict(String district) {
        this.district = district;
    }

    public String getState() {
        return state;
    }

    public void setState(String state) {
        this.state = state;
    }

    public String getPincode() {
        return pincode;
    }

    public void setPincode(String pincode) {
        this.pincode = pincode;
    }

    public BigDecimal getFarmSize() {
        return farmSize;
    }

    public void setFarmSize(BigDecimal farmSize) {
        this.farmSize = farmSize;
    }

    public String getPrimaryCrops() {
        return primaryCrops;
    }

    public void setPrimaryCrops(String primaryCrops) {
        this.primaryCrops = primaryCrops;
    }

    public String getApprovalStatus() {
        return approvalStatus;
    }

    public String getAadhaarNumber() {
        return aadhaarNumber;
    }

    public String getAadhaarLastFour() {
        return aadhaarLastFour;
    }

    public void setApprovalStatus(String approvalStatus) {
        this.approvalStatus = approvalStatus;
    }
}
