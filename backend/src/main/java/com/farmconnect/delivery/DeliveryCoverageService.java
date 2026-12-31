package com.farmconnect.delivery;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Decides whether a farm can deliver to a point. This is the only place the coverage rule lives:
 * farm discovery, the basket check and order placement all go through it.
 *
 * <p>The rule covers distance only. It says nothing about rider availability, which
 * {@link DeliveryDispatchService} resolves when an order is ready for pickup.
 */
@Service
public class DeliveryCoverageService {
    private final double maxDistanceKm;

    public DeliveryCoverageService(
            @Value("${farmconnect.delivery.max-distance-km}") double maxDistanceKm) {
        if (!Double.isFinite(maxDistanceKm) || maxDistanceKm <= 0) {
            throw new IllegalArgumentException(
                    "FARMCONNECT_DELIVERY_MAX_DISTANCE_KM must be a positive number of kilometres");
        }
        this.maxDistanceKm = maxDistanceKm;
    }

    public double maxDistanceKm() {
        return maxDistanceKm;
    }

    /** Validates request coordinates; returns null when no location was supplied. */
    public DeliveryPoint parsePoint(Double latitude, Double longitude) {
        if (latitude == null && longitude == null) {
            return null;
        }
        if (latitude == null || longitude == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide both latitude and longitude");
        }
        if (!(latitude >= -90 && latitude <= 90) || !(longitude >= -180 && longitude <= 180)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Latitude or longitude is outside the valid range");
        }
        return new DeliveryPoint(latitude, longitude);
    }

    public Coverage coverage(Double farmLatitude, Double farmLongitude, DeliveryPoint destination) {
        if (farmLatitude == null || farmLongitude == null || destination == null) {
            return new Coverage(DeliveryStatus.UNKNOWN, null);
        }
        double distance = DeliveryDispatchService.distanceKm(
                farmLatitude, farmLongitude, destination.latitude(), destination.longitude());
        return new Coverage(
                distance <= maxDistanceKm ? DeliveryStatus.DELIVERABLE : DeliveryStatus.OUT_OF_RANGE,
                Math.round(distance * 10) / 10.0);
    }

    public enum DeliveryStatus {
        DELIVERABLE,
        OUT_OF_RANGE,
        /** The farm or the consumer has no coordinates, so coverage cannot be determined. */
        UNKNOWN,
        /** The farm is not currently trading on the marketplace. */
        UNAVAILABLE
    }

    public record DeliveryPoint(double latitude, double longitude) {
    }

    public record Coverage(DeliveryStatus status, Double distanceKm) {
    }
}
