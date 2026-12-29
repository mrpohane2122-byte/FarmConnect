package com.farmconnect.catalog;

import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
public class ProductService {
    private static final String PRODUCT_COLUMNS = """
            SELECT p.id, p.farm_id, f.farm_name, f.location, p.name, p.description,
                   p.category, p.price, p.unit, p.stock_quantity, p.harvest_date, p.image_url,
                   ia.id AS image_id, ia.secure_url AS asset_image_url
            FROM products p
            JOIN farms f ON f.id = p.farm_id
            LEFT JOIN image_assets ia
                ON ia.product_id = p.id AND ia.image_type = 'PRODUCT'
            """;

    private final JdbcTemplate jdbc;
    private final FarmerProfileRepository farmers;

    public ProductService(JdbcTemplate jdbc, FarmerProfileRepository farmers) {
        this.jdbc = jdbc;
        this.farmers = farmers;
    }

    @Transactional(readOnly = true)
    public List<ProductController.ProductResponse> search(String query) {
        String normalized = query == null ? "" : query.trim();
        String sql = PRODUCT_COLUMNS + """
                WHERE p.status = 'ACTIVE' AND p.stock_quantity > 0
                """ + (normalized.isEmpty() ? "" : "AND (lower(p.name) LIKE lower(?) OR lower(f.farm_name) LIKE lower(?)) ")
                + "ORDER BY p.name";
        if (normalized.isEmpty()) {
            return jdbc.query(sql, this::mapProduct);
        }
        String match = "%" + normalized + "%";
        return jdbc.query(sql, this::mapProduct, match, match);
    }

    @Transactional(readOnly = true)
    public List<ProductController.ProductResponse> farmerProducts(UserAccount user) {
        FarmerProfile profile = requireActiveFarmer(user);
        UUID farmId = findFarmId(profile);
        if (farmId == null) {
            return List.of();
        }
        return jdbc.query(
                PRODUCT_COLUMNS + " WHERE p.farm_id = ? AND p.status <> 'INACTIVE' ORDER BY p.name",
                this::mapProduct,
                farmId);
    }

    @Transactional
    public ProductController.ProductResponse create(UserAccount user, ProductRequest request) {
        FarmerProfile profile = requireActiveFarmer(user);
        UUID farmId = ensureFarm(profile);
        UUID productId = UUID.randomUUID();
        String status = request.stockQuantity() > 0 ? "ACTIVE" : "SOLD_OUT";
        jdbc.update("""
                INSERT INTO products
                    (id, farm_id, name, description, category, price, unit, stock_quantity, harvest_date, image_url, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                productId, farmId, request.name().trim(), nullableTrim(request.description()),
                request.category().trim(), request.price(), request.unit().trim(), request.stockQuantity(),
                request.harvestDate(), nullableTrim(request.imageUrl()), status);
        return getProduct(productId);
    }

    @Transactional
    public ProductController.ProductResponse update(UserAccount user, UUID productId, ProductRequest request) {
        UUID farmId = findFarmId(requireActiveFarmer(user));
        if (farmId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
        int updated = jdbc.update("""
                UPDATE products
                SET name = ?, description = ?, category = ?, price = ?, unit = ?,
                    stock_quantity = ?, harvest_date = ?, image_url = ?,
                    status = CASE WHEN ? > 0 THEN 'ACTIVE' ELSE 'SOLD_OUT' END
                WHERE id = ? AND farm_id = ?
                """,
                request.name().trim(), nullableTrim(request.description()), request.category().trim(),
                request.price(), request.unit().trim(), request.stockQuantity(), request.harvestDate(),
                nullableTrim(request.imageUrl()), request.stockQuantity(), productId, farmId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
        return getProduct(productId);
    }

    @Transactional
    public void remove(UserAccount user, UUID productId) {
        UUID farmId = findFarmId(requireActiveFarmer(user));
        if (farmId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
        int updated = jdbc.update(
                "UPDATE products SET status = 'INACTIVE' WHERE id = ? AND farm_id = ?",
                productId, farmId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
    }

    private FarmerProfile requireActiveFarmer(UserAccount user) {
        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer approval is required");
        }
        FarmerProfile profile = farmers.findByUserId(user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer profile not found"));
        if (!"ACTIVE".equals(profile.getApprovalStatus())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer approval is required");
        }
        return profile;
    }

    private UUID findFarmId(FarmerProfile profile) {
        return jdbc.query("""
                SELECT id FROM farms WHERE farmer_id = ? ORDER BY created_at LIMIT 1
                """, result -> result.next() ? result.getObject(1, UUID.class) : null, profile.getId());
    }

    private UUID ensureFarm(FarmerProfile profile) {
        UUID farmId = findFarmId(profile);
        if (farmId == null) {
            farmId = jdbc.queryForObject("""
                    INSERT INTO farms (farmer_id, farm_name, location)
                    VALUES (?, ?, ?)
                    RETURNING id
                    """, UUID.class, profile.getId(), profile.getFarmName(), location(profile));
        }
        return farmId;
    }

    private ProductController.ProductResponse getProduct(UUID productId) {
        return jdbc.queryForObject(
                PRODUCT_COLUMNS + " WHERE p.id = ?",
                this::mapProduct,
                productId);
    }

    private ProductController.ProductResponse mapProduct(java.sql.ResultSet result, int rowNumber)
            throws java.sql.SQLException {
        return new ProductController.ProductResponse(
                result.getObject("id", UUID.class),
                result.getObject("farm_id", UUID.class),
                result.getString("farm_name"),
                result.getString("location"),
                result.getString("name"),
                result.getString("description"),
                result.getString("category"),
                result.getBigDecimal("price"),
                result.getString("unit"),
                result.getInt("stock_quantity"),
                result.getObject("harvest_date", LocalDate.class),
                result.getString("asset_image_url") == null
                        ? result.getString("image_url")
                        : result.getString("asset_image_url"),
                result.getObject("image_id", UUID.class));
    }

    private static String location(FarmerProfile profile) {
        return String.join(", ", List.of(
                profile.getFarmAddress(),
                profile.getVillage(),
                profile.getDistrict(),
                profile.getState(),
                profile.getPincode()).stream()
                .filter(value -> value != null && !value.isBlank())
                .toList());
    }

    private static String nullableTrim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record ProductRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 160) String name,
            @jakarta.validation.constraints.Size(max = 4000) String description,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 100) String category,
            @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Positive BigDecimal price,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 40) String unit,
            @jakarta.validation.constraints.PositiveOrZero int stockQuantity,
            LocalDate harvestDate,
            @jakarta.validation.constraints.Size(max = 2000) String imageUrl) {
    }
}
