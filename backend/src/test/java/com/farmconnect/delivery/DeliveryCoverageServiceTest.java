package com.farmconnect.delivery;

import com.farmconnect.delivery.DeliveryCoverageService.Coverage;
import com.farmconnect.delivery.DeliveryCoverageService.DeliveryPoint;
import com.farmconnect.delivery.DeliveryCoverageService.DeliveryStatus;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeliveryCoverageServiceTest {
    private static final DeliveryPoint PUNE = new DeliveryPoint(18.5204, 73.8567);
    private final DeliveryCoverageService coverage = new DeliveryCoverageService(50);

    @Test
    void appliesTheConfiguredRadius() {
        // Lonavala is roughly 55 km from central Pune.
        assertEquals(DeliveryStatus.OUT_OF_RANGE, coverage.coverage(18.7546, 73.4062, PUNE).status());
        assertEquals(DeliveryStatus.DELIVERABLE,
                new DeliveryCoverageService(60).coverage(18.7546, 73.4062, PUNE).status());
    }

    @Test
    void reportsUnknownInsteadOfGuessingWhenCoordinatesAreMissing() {
        assertEquals(new Coverage(DeliveryStatus.UNKNOWN, null), coverage.coverage(null, 73.8, PUNE));
        assertEquals(new Coverage(DeliveryStatus.UNKNOWN, null), coverage.coverage(18.5, 73.8, null));
    }

    @Test
    void rejectsPartialAndOutOfRangeCoordinates() {
        assertNull(coverage.parsePoint(null, null));
        assertThrows(ResponseStatusException.class, () -> coverage.parsePoint(18.5, null));
        assertThrows(ResponseStatusException.class, () -> coverage.parsePoint(91.0, 73.8));
        assertThrows(ResponseStatusException.class, () -> coverage.parsePoint(18.5, -180.1));
        assertThrows(ResponseStatusException.class, () -> coverage.parsePoint(Double.NaN, 73.8));
    }

    @Test
    void rejectsAnUnusableRadiusAtStartup() {
        assertThrows(IllegalArgumentException.class, () -> new DeliveryCoverageService(0));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryCoverageService(Double.NaN));
    }
}
