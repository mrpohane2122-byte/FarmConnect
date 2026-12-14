package com.farmconnect.catalog;

import com.farmconnect.user.UserAccount;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/farmer/products")
public class FarmerProductController {
    private final ProductService productService;

    public FarmerProductController(ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    public List<ProductController.ProductResponse> list(@AuthenticationPrincipal UserAccount user) {
        return productService.farmerProducts(user);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductController.ProductResponse create(
            @AuthenticationPrincipal UserAccount user,
            @Valid @RequestBody ProductService.ProductRequest request) {
        return productService.create(user, request);
    }

    @PutMapping("/{id}")
    public ProductController.ProductResponse update(
            @AuthenticationPrincipal UserAccount user,
            @PathVariable UUID id,
            @Valid @RequestBody ProductService.ProductRequest request) {
        return productService.update(user, id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal UserAccount user, @PathVariable UUID id) {
        productService.remove(user, id);
    }
}
