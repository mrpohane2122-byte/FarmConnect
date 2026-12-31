package com.farmconnect.farms;

import com.farmconnect.catalog.ProductController.ProductResponse;
import com.farmconnect.delivery.DeliveryCoverageService;
import com.farmconnect.delivery.DeliveryCoverageService.Coverage;
import com.farmconnect.delivery.DeliveryCoverageService.DeliveryPoint;
import com.farmconnect.delivery.DeliveryCoverageService.DeliveryStatus;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class FarmDiscoveryService {
    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_PAGE = 10_000;
    private static final int MAX_QUERY_LENGTH = 80;
    private static final int MAX_CATEGORY_LENGTH = 100;
    private static final int MAX_CHECKED_FARMS = 50;

    /** A farm is public only while both its application and its owner's account are active. */
    private static final String ACTIVE_FARMS = """
            FROM farms f
            JOIN farmers fm ON fm.id = f.farmer_id AND fm.approval_status = 'ACTIVE'
            JOIN users u ON u.id = fm.user_id AND u.status = 'ACTIVE'
            """;

    private static final String IN_STOCK = "p.farm_id = f.id AND p.status = 'ACTIVE' AND p.stock_quantity > 0";

    /** Same great-circle formula and earth radius as DeliveryDispatchService.distanceKm. */
    private static final String DISTANCE_KM = """
            (2 * 6371.0088 * asin(least(1.0, sqrt(
                power(sin(radians(:latitude - f.latitude::float8) / 2), 2)
                + cos(radians(f.latitude::float8)) * cos(radians(:latitude))
                * power(sin(radians(:longitude - f.longitude::float8) / 2), 2)))))
            """;

    /**
     * Village, district and state only. farms.location also holds the street address, which may be
     * the farmer's home, so it is not returned here.
     */
    private static final String LOCALITY = """
            concat_ws(', ', nullif(trim(fm.village), ''), nullif(trim(fm.district), ''),
                      nullif(trim(fm.state), '')) AS locality
            """;

    private static final String COVER_IMAGE = """
            COALESCE((SELECT ia.secure_url FROM image_assets ia
                      WHERE ia.farm_id = f.id AND ia.image_type = 'FARM_COVER'), f.farm_image) AS image_url
            """;

    private static final String FARM_COLUMNS = "f.id, f.farm_name, f.description, f.latitude, f.longitude, "
            + LOCALITY + ", " + COVER_IMAGE + ", "
            + "(SELECT COUNT(*) FROM products p WHERE " + IN_STOCK + ") AS product_count, "
            + "ARRAY(SELECT DISTINCT lower(trim(p.category)) FROM products p WHERE " + IN_STOCK
            + " ORDER BY 1) AS categories";

    private final NamedParameterJdbcTemplate jdbc;
    private final DeliveryCoverageService coverage;

    public FarmDiscoveryService(NamedParameterJdbcTemplate jdbc, DeliveryCoverageService coverage) {
        this.jdbc = jdbc;
        this.coverage = coverage;
    }

    /**
     * With a location, returns only farms that can deliver there. Without one, returns every active
     * farm marked UNKNOWN so visitors can browse before choosing an address.
     */
    @Transactional(readOnly = true)
    public FarmPage discover(
            Double latitude, Double longitude, String query, String category, int page, int size) {
        DeliveryPoint point = coverage.parsePoint(latitude, longitude);
        String search = searchText(query);
        String categoryName = categoryText(category);
        MapSqlParameterSource params = pageParams(page, size);

        StringBuilder where = new StringBuilder("WHERE TRUE");
        addCoverageFilter(where, params, point);
        if (search != null) {
            params.addValue("pattern", likePattern(search));
        }
        if (categoryName != null) {
            params.addValue("category", categoryName);
        }
        if (search != null || categoryName != null) {
            String productMatches = "EXISTS (SELECT 1 FROM products p WHERE " + IN_STOCK
                    + (categoryName == null ? "" : " AND lower(trim(p.category)) = :category")
                    + (search == null ? "" : " AND (lower(p.name) LIKE :pattern OR lower(p.category) LIKE :pattern"
                            // Inside a category, a farm-name match still needs produce of that category.
                            + (categoryName == null ? ")" : " OR lower(f.farm_name) LIKE :pattern)"))
                    + ")";
            where.append(" AND (").append(productMatches)
                    .append(search != null && categoryName == null ? " OR lower(f.farm_name) LIKE :pattern" : "")
                    .append(")");
        }

        Long total = jdbc.queryForObject("SELECT COUNT(*) " + ACTIVE_FARMS + where, params, Long.class);
        String matchedProducts = search == null
                ? "NULL::text[]"
                : "ARRAY(SELECT p.name FROM products p WHERE " + IN_STOCK
                        + (categoryName == null ? "" : " AND lower(trim(p.category)) = :category")
                        + " AND lower(p.name) LIKE :pattern ORDER BY p.name, p.id LIMIT 3)";
        // Farms with something to sell come first, then nearest; id keeps paging stable.
        String order = " ORDER BY (EXISTS (SELECT 1 FROM products p WHERE " + IN_STOCK + ")) DESC, "
                + (point == null ? "" : DISTANCE_KM + ", ") + "lower(f.farm_name), f.id LIMIT :limit OFFSET :offset";
        List<FarmSummary> items = jdbc.query(
                "SELECT " + FARM_COLUMNS + ", " + matchedProducts + " AS matched_products "
                        + ACTIVE_FARMS + where + order,
                params, (result, row) -> mapFarm(result, point, strings(result, "matched_products")));
        return new FarmPage(items, page, size, total == null ? 0 : total, coverage.maxDistanceKm());
    }

    /** Categories that farms serving the location have in stock right now. */
    @Transactional(readOnly = true)
    public List<CategoryCount> categories(Double latitude, Double longitude) {
        DeliveryPoint point = coverage.parsePoint(latitude, longitude);
        MapSqlParameterSource params = new MapSqlParameterSource();
        StringBuilder where = new StringBuilder("WHERE TRUE");
        addCoverageFilter(where, params, point);
        return jdbc.query("SELECT lower(trim(p.category)) AS name, COUNT(DISTINCT f.id) AS farm_count "
                        + ACTIVE_FARMS + "JOIN products p ON " + IN_STOCK + " " + where
                        + " GROUP BY 1 ORDER BY 2 DESC, 1",
                params, (result, row) -> new CategoryCount(result.getString("name"), result.getInt("farm_count")));
    }

    @Transactional(readOnly = true)
    public FarmSummary details(UUID farmId, Double latitude, Double longitude) {
        DeliveryPoint point = coverage.parsePoint(latitude, longitude);
        return jdbc.query("SELECT " + FARM_COLUMNS + " " + ACTIVE_FARMS + "WHERE f.id = :farmId",
                        new MapSqlParameterSource("farmId", farmId),
                        (result, row) -> mapFarm(result, point, List.of()))
                .stream().findFirst()
                .orElseThrow(FarmDiscoveryService::farmNotFound);
    }

    /** One farm's catalog, including sold-out produce so the page can show it as unavailable. */
    @Transactional(readOnly = true)
    public PageResponse<ProductResponse> products(
            UUID farmId, String query, String category, int page, int size) {
        String search = searchText(query);
        String categoryName = categoryText(category);
        MapSqlParameterSource params = pageParams(page, size).addValue("farmId", farmId);
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 " + ACTIVE_FARMS + "WHERE f.id = :farmId)", params, Boolean.class);
        if (!Boolean.TRUE.equals(exists)) {
            throw farmNotFound();
        }

        String where = "WHERE f.id = :farmId AND p.status <> 'INACTIVE'";
        if (search != null) {
            where += " AND (lower(p.name) LIKE :pattern OR lower(p.category) LIKE :pattern)";
            params.addValue("pattern", likePattern(search));
        }
        if (categoryName != null) {
            where += " AND lower(trim(p.category)) = :category";
            params.addValue("category", categoryName);
        }
        String from = ACTIVE_FARMS + "JOIN products p ON p.farm_id = f.id ";
        Long total = jdbc.queryForObject("SELECT COUNT(*) " + from + where, params, Long.class);
        List<ProductResponse> items = jdbc.query("""
                SELECT p.id, p.farm_id, f.farm_name, p.name, p.description, p.category, p.price, p.unit,
                       CASE WHEN p.status = 'ACTIVE' THEN p.stock_quantity ELSE 0 END AS stock_quantity,
                       p.harvest_date, COALESCE(ia.secure_url, p.image_url) AS image_url, ia.id AS image_id,
                """ + LOCALITY + from
                + "LEFT JOIN image_assets ia ON ia.product_id = p.id AND ia.image_type = 'PRODUCT' " + where
                + " ORDER BY (p.status = 'ACTIVE' AND p.stock_quantity > 0) DESC, lower(p.name), p.id"
                + " LIMIT :limit OFFSET :offset", params, FarmDiscoveryService::mapProduct);
        return new PageResponse<>(items, page, size, total == null ? 0 : total);
    }

    /** Re-checks the farms in a basket against a delivery point, in request order. */
    @Transactional(readOnly = true)
    public List<FarmDelivery> deliveryCheck(List<UUID> farmIds, Double latitude, Double longitude) {
        List<UUID> ids = farmIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty() || ids.size() > MAX_CHECKED_FARMS) {
            throw badRequest("Check between 1 and " + MAX_CHECKED_FARMS + " farms at a time");
        }
        DeliveryPoint point = coverage.parsePoint(latitude, longitude);
        Map<UUID, FarmDelivery> found = new HashMap<>();
        jdbc.query("SELECT f.id, f.farm_name, f.latitude, f.longitude " + ACTIVE_FARMS + "WHERE f.id IN (:ids)",
                new MapSqlParameterSource("ids", ids), result -> {
                    UUID id = result.getObject("id", UUID.class);
                    Coverage farmCoverage = coverage(result, point);
                    found.put(id, new FarmDelivery(
                            id, result.getString("farm_name"), farmCoverage.status(), farmCoverage.distanceKm()));
                });
        return ids.stream()
                .map(id -> found.getOrDefault(id, new FarmDelivery(id, null, DeliveryStatus.UNAVAILABLE, null)))
                .toList();
    }

    private void addCoverageFilter(StringBuilder where, MapSqlParameterSource params, DeliveryPoint point) {
        if (point == null) {
            return;
        }
        where.append(" AND f.latitude IS NOT NULL AND f.longitude IS NOT NULL AND ")
                .append(DISTANCE_KM).append(" <= :maxDistanceKm");
        params.addValue("latitude", point.latitude())
                .addValue("longitude", point.longitude())
                .addValue("maxDistanceKm", coverage.maxDistanceKm());
    }

    private FarmSummary mapFarm(ResultSet result, DeliveryPoint point, List<String> matchedProducts)
            throws SQLException {
        Coverage farmCoverage = coverage(result, point);
        return new FarmSummary(
                result.getObject("id", UUID.class),
                result.getString("farm_name"),
                result.getString("description"),
                result.getString("locality"),
                result.getString("image_url"),
                strings(result, "categories"),
                result.getInt("product_count"),
                farmCoverage.distanceKm(),
                farmCoverage.status(),
                matchedProducts);
    }

    private Coverage coverage(ResultSet result, DeliveryPoint point) throws SQLException {
        boolean located = result.getObject("latitude") != null && result.getObject("longitude") != null;
        return coverage.coverage(
                located ? result.getDouble("latitude") : null,
                located ? result.getDouble("longitude") : null,
                point);
    }

    private static ProductResponse mapProduct(ResultSet result, int row) throws SQLException {
        return new ProductResponse(
                result.getObject("id", UUID.class),
                result.getObject("farm_id", UUID.class),
                result.getString("farm_name"),
                result.getString("locality"),
                result.getString("name"),
                result.getString("description"),
                result.getString("category"),
                result.getBigDecimal("price"),
                result.getString("unit"),
                result.getInt("stock_quantity"),
                result.getObject("harvest_date", LocalDate.class),
                result.getString("image_url"),
                result.getObject("image_id", UUID.class));
    }

    private static List<String> strings(ResultSet result, String column) throws SQLException {
        Array array = result.getArray(column);
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }

    private static MapSqlParameterSource pageParams(int page, int size) {
        if (page < 0 || page > MAX_PAGE) {
            throw badRequest("Page must be between 0 and " + MAX_PAGE);
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw badRequest("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        return new MapSqlParameterSource().addValue("limit", size).addValue("offset", page * size);
    }

    private static String searchText(String value) {
        return normalized(value, MAX_QUERY_LENGTH, "Search");
    }

    private static String categoryText(String value) {
        return normalized(value, MAX_CATEGORY_LENGTH, "Category");
    }

    private static String normalized(String value, int maxLength, String label) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength || trimmed.indexOf('\0') >= 0) {
            throw badRequest(label + " must be valid text of at most " + maxLength + " characters");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** Escapes LIKE wildcards so a search for "%" is literal rather than matching everything. */
    private static String likePattern(String search) {
        return "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException farmNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "This farm is not available");
    }

    public record FarmSummary(
            UUID id,
            String name,
            String description,
            String location,
            String imageUrl,
            List<String> categories,
            int productCount,
            Double distanceKm,
            DeliveryStatus deliveryStatus,
            List<String> matchedProducts) {
    }

    public record FarmPage(
            List<FarmSummary> items, int page, int size, long totalItems, double maxDeliveryDistanceKm) {
    }

    public record PageResponse<T>(List<T> items, int page, int size, long totalItems) {
    }

    public record CategoryCount(String name, int farmCount) {
    }

    public record FarmDelivery(UUID farmId, String farmName, DeliveryStatus deliveryStatus, Double distanceKm) {
    }
}
