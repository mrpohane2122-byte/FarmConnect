package com.farmconnect.delivery;

import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/delivery")
public class DeliveryRealtimeController {
    private final DeliveryDispatchService deliveries;

    public DeliveryRealtimeController(DeliveryDispatchService deliveries) {
        this.deliveries = deliveries;
    }

    @GetMapping("/profile")
    public DeliveryDispatchService.PartnerProfile profile(@AuthenticationPrincipal UserAccount user) {
        return deliveries.profile(user);
    }

    @PutMapping("/profile")
    public DeliveryDispatchService.PartnerProfile updateProfile(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody DeliveryDispatchService.VehicleUpdate update) {
        return deliveries.updateProfile(user, update);
    }

    @PutMapping("/availability")
    public DeliveryDispatchService.PartnerProfile availability(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody DeliveryDispatchService.AvailabilityUpdate update) {
        return deliveries.setAvailability(user, update);
    }

    @GetMapping("/offers")
    public List<DeliveryDispatchService.OfferResponse> offers(@AuthenticationPrincipal UserAccount user) {
        return deliveries.offers(user);
    }

    @PatchMapping("/offers/{offerId}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(
            @AuthenticationPrincipal UserAccount user,
            @PathVariable UUID offerId) {
        deliveries.acceptOffer(user, offerId);
    }

    @PatchMapping("/offers/{offerId}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(
            @AuthenticationPrincipal UserAccount user,
            @PathVariable UUID offerId) {
        deliveries.rejectOffer(user, offerId);
    }

    @PatchMapping("/jobs/{farmerOrderId}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateStatus(
            @AuthenticationPrincipal UserAccount user,
            @PathVariable UUID farmerOrderId,
            @Valid @RequestBody DeliveryDispatchService.StatusUpdate update) {
        deliveries.advanceStatus(user, farmerOrderId, update);
    }

    @GetMapping("/earnings")
    public DeliveryDispatchService.EarningsSummary earnings(@AuthenticationPrincipal UserAccount user) {
        return deliveries.earnings(user);
    }
}
