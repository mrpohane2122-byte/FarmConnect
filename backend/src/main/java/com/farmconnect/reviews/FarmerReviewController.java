package com.farmconnect.reviews;

import com.farmconnect.user.UserAccount;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/farmer/reviews")
public class FarmerReviewController {
    private final ReviewService reviews;

    public FarmerReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    public List<ReviewService.FarmerReviewResponse> list(@AuthenticationPrincipal UserAccount user) {
        return reviews.farmerReviews(user);
    }
}
