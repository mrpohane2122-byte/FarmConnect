package com.farmconnect.reviews;

import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/reviews")
public class ReviewController {
    private final ReviewService reviews;

    public ReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/farm/{farmId}")
    public List<ReviewService.ReviewResponse> byFarm(@PathVariable UUID farmId) {
        return reviews.farmReviews(farmId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewService.ReviewResponse submit(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody ReviewService.ReviewRequest request) {
        return reviews.submit(user, request);
    }
}
