package com.farmconnect.reviews;

import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ReviewService {
    private final JdbcTemplate jdbc;
    private final FarmerProfileRepository farmers;

    public ReviewService(JdbcTemplate jdbc, FarmerProfileRepository farmers) {
        this.jdbc = jdbc;
        this.farmers = farmers;
    }

    @Transactional(readOnly = true)
    public List<ReviewResponse> farmReviews(UUID farmId) {
        return jdbc.query("""
                SELECT r.id, r.rating, r.review_text, r.created_at, u.name AS reviewer_name
                FROM reviews r
                JOIN users u ON u.id = r.user_id
                WHERE r.farm_id = ?
                ORDER BY r.created_at DESC
                """, this::mapReview, farmId);
    }

    @Transactional(readOnly = true)
    public List<FarmerReviewResponse> farmerReviews(UserAccount user) {
        FarmerProfile farmer = requireActiveFarmer(user);
        return jdbc.query("""
                SELECT r.id, f.farm_name, u.name AS reviewer_name, r.rating, r.review_text, r.created_at
                FROM reviews r
                JOIN farms f ON f.id = r.farm_id
                JOIN users u ON u.id = r.user_id
                WHERE f.farmer_id = ?
                ORDER BY r.created_at DESC
                """, (result, row) -> new FarmerReviewResponse(
                result.getObject("id", UUID.class),
                result.getString("farm_name"),
                result.getString("reviewer_name"),
                result.getInt("rating"),
                result.getString("review_text"),
                result.getTimestamp("created_at").toInstant()), farmer.getId());
    }

    @Transactional
    public ReviewResponse submit(UserAccount user, ReviewRequest request) {
        if (user.getRole() != UserRole.CONSUMER || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An active consumer account is required");
        }
        Integer deliveredOrders = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM order_items oi
                JOIN orders o ON o.id = oi.order_id
                JOIN farmer_orders fo ON fo.order_item_id = oi.id
                JOIN products p ON p.id = oi.product_id
                WHERE o.user_id = ? AND p.farm_id = ? AND fo.status = 'DELIVERED'
                """, Integer.class, user.getId(), request.farmId());
        if (deliveredOrders == null || deliveredOrders == 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "A delivered order from this farm is required to leave a review");
        }
        Integer previousReviews = jdbc.queryForObject(
                "SELECT COUNT(*) FROM reviews WHERE user_id = ? AND farm_id = ?",
                Integer.class, user.getId(), request.farmId());

        UUID reviewId = jdbc.queryForObject("""
                INSERT INTO reviews (user_id, farm_id, rating, review_text)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id, farm_id)
                DO UPDATE SET rating = EXCLUDED.rating,
                              review_text = EXCLUDED.review_text,
                              created_at = CURRENT_TIMESTAMP
                RETURNING id
                """, UUID.class, user.getId(), request.farmId(), request.rating(), nullableTrim(request.reviewText()));
        if (previousReviews == null || previousReviews == 0) {
            String farmName = jdbc.queryForObject(
                    "SELECT farm_name FROM farms WHERE id = ?", String.class, request.farmId());
            UUID farmerUserId = jdbc.queryForObject("""
                    SELECT fp.user_id FROM farms f
                    JOIN farmers fp ON fp.id = f.farmer_id
                    WHERE f.id = ?
                    """, UUID.class, request.farmId());
            jdbc.update("""
                    INSERT INTO notifications (user_id, title, message)
                    VALUES (?, 'New customer review', ?)
                    """, farmerUserId,
                    user.getName() + " left a " + request.rating() + "-star review for " + farmName + ".");
        }
        return jdbc.queryForObject("""
                SELECT r.id, r.rating, r.review_text, r.created_at, u.name AS reviewer_name
                FROM reviews r
                JOIN users u ON u.id = r.user_id
                WHERE r.id = ?
                """, this::mapReview, reviewId);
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

    private ReviewResponse mapReview(java.sql.ResultSet result, int row) throws java.sql.SQLException {
        return new ReviewResponse(
                result.getObject("id", UUID.class),
                result.getString("reviewer_name"),
                result.getInt("rating"),
                result.getString("review_text"),
                result.getTimestamp("created_at").toInstant());
    }

    private String nullableTrim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record ReviewRequest(
            @jakarta.validation.constraints.NotNull UUID farmId,
            @jakarta.validation.constraints.NotNull
            @jakarta.validation.constraints.Min(1)
            @jakarta.validation.constraints.Max(5) Integer rating,
            @jakarta.validation.constraints.Size(max = 1200) String reviewText) {
    }

    public record ReviewResponse(UUID id, String reviewerName, int rating, String reviewText, Instant createdAt) {
    }

    public record FarmerReviewResponse(
            UUID id, String farmName, String reviewerName, int rating, String reviewText, Instant createdAt) {
    }
}
