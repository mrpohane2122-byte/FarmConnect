package com.farmconnect.catalog;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/products")
public class ProductController {
    private final ProductService productService;

    public ProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public List<ProductResponse> search(@RequestParam(required = false) String q) {
        return productService.search(q);
    }

    public record ProductResponse(
            UUID id,
            UUID farmId,
            String farmName,
            String location,
            String name,
            String description,
            String category,
            BigDecimal price,
            String unit,
            int stockQuantity,
            LocalDate harvestDate,
            String imageUrl,
            UUID imageId) {}
}
