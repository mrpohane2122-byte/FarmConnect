package com.farmconnect.farms;

import com.farmconnect.catalog.ProductController;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Public, read-only farm discovery. */
@RestController
@RequestMapping("/api/farms")
public class FarmController {
    private final FarmDiscoveryService farms;

    public FarmController(FarmDiscoveryService farms) {
        this.farms = farms;
    }

    @GetMapping("/discover")
    public FarmDiscoveryService.FarmPage discover(
            @RequestParam(required = false) Double latitude,
            @RequestParam(required = false) Double longitude,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "12") int size) {
        return farms.discover(latitude, longitude, q, category, page, size);
    }

    @GetMapping("/categories")
    public List<FarmDiscoveryService.CategoryCount> categories(
            @RequestParam(required = false) Double latitude,
            @RequestParam(required = false) Double longitude) {
        return farms.categories(latitude, longitude);
    }

    @GetMapping("/delivery-check")
    public List<FarmDiscoveryService.FarmDelivery> deliveryCheck(
            @RequestParam List<UUID> farmIds,
            @RequestParam Double latitude,
            @RequestParam Double longitude) {
        return farms.deliveryCheck(farmIds, latitude, longitude);
    }

    @GetMapping("/{farmId}")
    public FarmDiscoveryService.FarmSummary details(
            @PathVariable UUID farmId,
            @RequestParam(required = false) Double latitude,
            @RequestParam(required = false) Double longitude) {
        return farms.details(farmId, latitude, longitude);
    }

    @GetMapping("/{farmId}/products")
    public FarmDiscoveryService.PageResponse<ProductController.ProductResponse> products(
            @PathVariable UUID farmId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "24") int size) {
        return farms.products(farmId, q, category, page, size);
    }
}
