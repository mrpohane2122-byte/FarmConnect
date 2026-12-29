package com.farmconnect.farmer;

import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserAccountRepository;
import com.farmconnect.user.UserRole;
import com.farmconnect.images.ImageUploadService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

@Service
public class FarmerProfileService {
    private final FarmerProfileRepository farmers;
    private final UserAccountRepository users;
    private final JdbcTemplate jdbc;
    private final ImageUploadService images;

    public FarmerProfileService(
            FarmerProfileRepository farmers,
            UserAccountRepository users,
            JdbcTemplate jdbc,
            ImageUploadService images) {
        this.farmers = farmers;
        this.users = users;
        this.jdbc = jdbc;
        this.images = images;
    }

    @Transactional(readOnly = true)
    public FarmerProfileResponse get(UserAccount user) {
        FarmerProfile farmer = requireActiveFarmer(user);
        return response(user, farmer);
    }

    @Transactional
    public FarmerProfileResponse update(UserAccount user, FarmerProfileUpdateRequest request) {
        FarmerProfile farmer = requireActiveFarmer(user);
        if ((request.latitude() == null) != (request.longitude() == null)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Provide both farm latitude and longitude");
        }
        user.setName(request.name().trim());
        user.setPhone(nullableTrim(request.phone()));
        farmer.setFarmName(request.farmName().trim());
        farmer.setFarmAddress(request.farmAddress().trim());
        farmer.setVillage(request.village().trim());
        farmer.setDistrict(request.district().trim());
        farmer.setState(request.state().trim());
        farmer.setPincode(request.pincode().trim());
        farmer.setFarmSize(request.farmSize());
        farmer.setPrimaryCrops(request.primaryCrops().trim());
        UserAccount savedUser = users.save(user);
        farmers.save(farmer);
        int updatedFarms = jdbc.update("""
                UPDATE farms
                SET farm_name = ?, location = ?, latitude = ?, longitude = ?
                WHERE id = (
                    SELECT id FROM farms WHERE farmer_id = ? ORDER BY created_at LIMIT 1
                )
                """, farmer.getFarmName(), farmLocation(farmer),
                request.latitude(), request.longitude(), farmer.getId());
        if (updatedFarms == 0) {
            jdbc.update("""
                    INSERT INTO farms (farmer_id, farm_name, location, latitude, longitude)
                    VALUES (?, ?, ?, ?, ?)
                    """, farmer.getId(), farmer.getFarmName(), farmLocation(farmer),
                    request.latitude(), request.longitude());
        }
        return response(savedUser, farmer);
    }

    private FarmerProfile requireActiveFarmer(UserAccount user) {
        if (user.getRole() != UserRole.FARMER || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An active farmer account is required");
        }
        FarmerProfile farmer = farmers.findByUserId(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer profile not found"));
        if (!"ACTIVE".equals(farmer.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer approval is required");
        }
        return farmer;
    }

    private FarmerProfileResponse response(UserAccount user, FarmerProfile farmer) {
        List<double[]> coordinates = jdbc.query("""
                SELECT latitude, longitude FROM farms
                WHERE farmer_id = ? ORDER BY created_at LIMIT 1
                """, (result, row) -> result.getObject("latitude") == null
                ? null
                : new double[]{result.getDouble("latitude"), result.getDouble("longitude")}, farmer.getId());
        double[] location = coordinates.isEmpty() ? null : coordinates.get(0);
        ImageUploadService.FarmImagesResponse imageData = images.farmImagesFor(user);
        return new FarmerProfileResponse(
                user.getName(),
                user.getEmail(),
                user.getPhone(),
                farmer.getFarmName(),
                farmer.getFarmAddress(),
                farmer.getVillage(),
                farmer.getDistrict(),
                farmer.getState(),
                farmer.getPincode(),
                farmer.getFarmSize(),
                farmer.getPrimaryCrops(),
                farmer.getApprovalStatus(),
                location == null ? null : location[0],
                location == null ? null : location[1],
                imageData.cover() == null ? null : imageData.cover().url(),
                imageData.gallery());
    }

    private String nullableTrim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String farmLocation(FarmerProfile farmer) {
        return String.join(", ", List.of(
                farmer.getFarmAddress(),
                farmer.getVillage(),
                farmer.getDistrict(),
                farmer.getState(),
                farmer.getPincode()).stream()
                .filter(value -> value != null && !value.isBlank())
                .toList());
    }

    public record FarmerProfileUpdateRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 30) String phone,
            @NotBlank @Size(max = 160) String farmName,
            @NotBlank @Size(max = 500) String farmAddress,
            @NotBlank @Size(max = 120) String village,
            @NotBlank @Size(max = 120) String district,
            @NotBlank @Size(max = 120) String state,
            @NotBlank @Size(max = 16) String pincode,
            @NotNull @jakarta.validation.constraints.Positive BigDecimal farmSize,
            @NotBlank @Size(max = 1200) String primaryCrops,
            @jakarta.validation.constraints.DecimalMin("-90") @jakarta.validation.constraints.DecimalMax("90")
            Double latitude,
            @jakarta.validation.constraints.DecimalMin("-180") @jakarta.validation.constraints.DecimalMax("180")
            Double longitude) {
    }

    public record FarmerProfileResponse(
            String name,
            String email,
            String phone,
            String farmName,
            String farmAddress,
            String village,
            String district,
            String state,
            String pincode,
            BigDecimal farmSize,
            String primaryCrops,
            String approvalStatus,
            Double latitude,
            Double longitude,
            String coverUrl,
            List<ImageUploadService.ImageResponse> gallery) {
    }
}
