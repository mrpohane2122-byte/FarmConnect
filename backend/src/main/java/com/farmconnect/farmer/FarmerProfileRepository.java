package com.farmconnect.farmer;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FarmerProfileRepository extends JpaRepository<FarmerProfile, UUID> {
    List<FarmerProfile> findByApprovalStatusOrderByFarmNameAsc(String approvalStatus);

    Optional<FarmerProfile> findByUserId(UUID userId);
}
