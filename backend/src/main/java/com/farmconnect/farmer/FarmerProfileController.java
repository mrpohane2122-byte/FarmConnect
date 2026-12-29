package com.farmconnect.farmer;

import com.farmconnect.images.ImageUploadService;
import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/farmer/profile")
public class FarmerProfileController {
    private final FarmerProfileService profiles;
    private final ImageUploadService images;

    public FarmerProfileController(FarmerProfileService profiles, ImageUploadService images) {
        this.profiles = profiles;
        this.images = images;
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

    @PostMapping("/cover")
    public ImageUploadService.ImageResponse uploadCover(
            @AuthenticationPrincipal UserAccount user,
            @RequestParam("file") MultipartFile file) {
        return images.uploadFarmCover(user, file);
    }

    @DeleteMapping("/cover")
    public void deleteCover(@AuthenticationPrincipal UserAccount user) {
        images.deleteFarmCover(user, null);
    }

    @PostMapping("/gallery")
    public ImageUploadService.ImageResponse uploadGallery(
            @AuthenticationPrincipal UserAccount user,
            @RequestParam("file") MultipartFile file) {
        return images.uploadFarmGallery(user, file);
    }

    @DeleteMapping("/gallery/{imageId}")
    public void deleteGallery(
            @AuthenticationPrincipal UserAccount user,
            @org.springframework.web.bind.annotation.PathVariable java.util.UUID imageId) {
        images.deleteFarmGallery(user, imageId);
    }
}
