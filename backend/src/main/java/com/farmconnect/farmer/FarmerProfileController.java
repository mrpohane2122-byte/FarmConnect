package com.farmconnect.farmer;

import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/farmer/profile")
public class FarmerProfileController {
    private final FarmerProfileService profiles;

    public FarmerProfileController(FarmerProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping
    public FarmerProfileService.FarmerProfileResponse get(@AuthenticationPrincipal UserAccount user) {
        return profiles.get(user);
    }

    @PutMapping
    public FarmerProfileService.FarmerProfileResponse update(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody FarmerProfileService.FarmerProfileUpdateRequest request) {
        return profiles.update(user, request);
    }
}
