package com.farmconnect.farms;

import com.farmconnect.auth.JwtService;
import com.farmconnect.user.UserAccountRepository;
import com.jayway.jsonpath.JsonPath;
import com.zaxxer.hikari.HikariDataSource;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Runs the real application and every Flyway migration against a throwaway PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class FarmMarketplaceIntegrationTest {
    private static final String PUNE = "latitude=18.5204&longitude=73.8567";
    private static final String DELHI = "latitude=28.6139&longitude=77.2090";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JwtService jwt;
    @Autowired
    private UserAccountRepository users;

    private UUID greenValley;
    private UUID hilltop;
    private UUID delhiFarm;
    private UUID unmapped;
    private UUID suspended;
    private UUID tomatoes;
    private UUID delhiMango;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("farmconnect.jwt.secret", () -> "integration-test-jwt-secret-0123456789abcdef");
        registry.add("farmconnect.pii-encryption-key", () -> "integration-test-pii-secret-0123456789abcdef");
        registry.add("farmconnect.delivery.max-distance-km", () -> "50");
        registry.add("cloudinary.api-key", () -> "test");
        registry.add("cloudinary.api-secret", () -> "test");
    }

    /** Owned by the context, so the scheduler and connections stop before the database does. */
    @TestConfiguration
    static class Database {
        @Bean(destroyMethod = "close")
        EmbeddedPostgres embeddedPostgres() throws IOException {
            return EmbeddedPostgres.start();
        }

        @Bean
        HikariDataSource dataSource(EmbeddedPostgres postgres) {
            HikariDataSource pool = new HikariDataSource();
            pool.setDataSource(postgres.getPostgresDatabase());
            return pool;
        }
    }

    @BeforeEach
    void seed() {
        jdbc.execute("TRUNCATE users, farmers, farms, products, orders CASCADE");
        greenValley = farm("Green Valley", 18.60, 73.90, "ACTIVE");
        hilltop = farm("Hilltop 100% Organic", 18.53, 73.86, "ACTIVE");
        delhiFarm = farm("Yamuna Fields", 28.62, 77.21, "ACTIVE");
        unmapped = farm("Unmapped Farm", null, null, "ACTIVE");
        suspended = farm("Suspended Farm", 18.52, 73.85, "SUSPENDED");
        tomatoes = product(greenValley, "Cherry Tomatoes", "vegetables", 10, "ACTIVE");
        product(greenValley, "Onions", "vegetables", 0, "SOLD_OUT");
        product(greenValley, "Old Listing", "grains", 5, "INACTIVE");
        product(hilltop, "Alphonso Mango", "Fruits", 4, "ACTIVE");
        product(hilltop, "Sold Tomato", "vegetables", 0, "SOLD_OUT");
        delhiMango = product(delhiFarm, "Mango", "fruits", 9, "ACTIVE");
        product(suspended, "Tomato", "vegetables", 9, "ACTIVE");
        product(unmapped, "Tomato", "vegetables", 9, "ACTIVE");
    }

    @Test
    void discoversOnlyFarmsThatDeliverToTheLocationNearestFirst() throws Exception {
        fetch("/api/farms/discover?" + PUNE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].name", contains("Hilltop 100% Organic", "Green Valley")))
                .andExpect(jsonPath("$.items[*].deliveryStatus", everyItem(is("DELIVERABLE"))))
                .andExpect(jsonPath("$.items[1].productCount", is(1)))
                .andExpect(jsonPath("$.items[1].categories", contains("vegetables")))
                .andExpect(jsonPath("$.items[1].distanceKm", is(10.0)))
                .andExpect(jsonPath("$.totalItems", is(2)));
        fetch("/api/farms/discover?" + DELHI)
                .andExpect(jsonPath("$.items[*].name", contains("Yamuna Fields")));
        fetch("/api/farms/discover?latitude=8.5&longitude=76.9")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", empty()))
                .andExpect(jsonPath("$.totalItems", is(0)));
    }

    @Test
    void withoutALocationFarmsAreListedWithUnknownDelivery() throws Exception {
        fetch("/api/farms/discover")
                .andExpect(jsonPath("$.items", hasSize(4)))
                .andExpect(jsonPath("$.items[*].name", not(contains("Suspended Farm"))))
                .andExpect(jsonPath("$.items[*].deliveryStatus", everyItem(is("UNKNOWN"))))
                .andExpect(jsonPath("$.items[0].distanceKm", nullValue()));
    }

    @Test
    void searchesByFarmNameProduceAndCategoryIgnoringCase() throws Exception {
        fetch("/api/farms/discover?q=gReEn vAl&" + PUNE)
                .andExpect(jsonPath("$.items[*].name", contains("Green Valley")))
                .andExpect(jsonPath("$.items[0].matchedProducts", empty()));
        fetch("/api/farms/discover?q=TOMATO&" + PUNE)
                .andExpect(jsonPath("$.items[*].name", contains("Green Valley")))
                .andExpect(jsonPath("$.items[0].matchedProducts", contains("Cherry Tomatoes")));
        fetch("/api/farms/discover?q=Vegetables&" + PUNE)
                .andExpect(jsonPath("$.items[*].name", contains("Green Valley")));
        fetch("/api/farms/discover?q=onion&" + PUNE).andExpect(jsonPath("$.items", empty()));
    }

    @Test
    void treatsLikeWildcardsInASearchAsText() throws Exception {
        mvc.perform(get("/api/farms/discover").param("q", "%"))
                .andExpect(jsonPath("$.items[*].name", contains("Hilltop 100% Organic")));
        mvc.perform(get("/api/farms/discover").param("q", "_")).andExpect(jsonPath("$.items", empty()));
        mvc.perform(get("/api/farms/discover").param("q", "\\")).andExpect(jsonPath("$.items", empty()));
        mvc.perform(get("/api/farms/discover").param("q", "' OR 1=1 --")).andExpect(jsonPath("$.items", empty()));
    }

    @Test
    void filtersByCategoryAndCombinesItWithSearch() throws Exception {
        fetch("/api/farms/discover?category=fruits&" + PUNE)
                .andExpect(jsonPath("$.items[*].name", contains("Hilltop 100% Organic")));
        fetch("/api/farms/discover?category=fruits&q=green&" + PUNE).andExpect(jsonPath("$.items", empty()));
        fetch("/api/farms/discover?category=vegetables&q=green&" + PUNE)
                .andExpect(jsonPath("$.items[*].name", contains("Green Valley")));
        fetch("/api/farms/categories?" + PUNE)
                .andExpect(jsonPath("$[*].name", containsInAnyOrder("fruits", "vegetables")))
                .andExpect(jsonPath("$[*].farmCount", contains(1, 1)));
    }

    @Test
    void pagesAreStableAndDoNotOverlap() throws Exception {
        String first = body("/api/farms/discover?size=2&page=0");
        String second = body("/api/farms/discover?size=2&page=1");
        java.util.List<String> names = new java.util.ArrayList<>(JsonPath.read(first, "$.items[*].name"));
        names.addAll(JsonPath.read(second, "$.items[*].name"));
        assertEquals(4, new java.util.HashSet<>(names).size());
        assertEquals(4, JsonPath.<Integer>read(second, "$.totalItems"));
        fetch("/api/farms/discover?size=2&page=9")
                .andExpect(jsonPath("$.items", empty())).andExpect(jsonPath("$.totalItems", is(4)));
    }

    @Test
    void rejectsInvalidInputWithTheStandardErrorBody() throws Exception {
        for (String url : new String[]{
                "/api/farms/discover?latitude=99&longitude=73", "/api/farms/discover?latitude=18.5",
                "/api/farms/discover?latitude=NaN&longitude=73", "/api/farms/discover?latitude=abc&longitude=73",
                "/api/farms/discover?size=0", "/api/farms/discover?size=51", "/api/farms/discover?page=-1",
                "/api/farms/discover?q=" + "a".repeat(81), "/api/farms/not-a-uuid",
                "/api/farms/not-a-uuid/products", "/api/farms/delivery-check?" + PUNE,
                "/api/farms/delivery-check?farmIds=" + greenValley}) {
            fetch(url).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").isNotEmpty());
        }
    }

    @Test
    void farmDetailsReportCoverageAndHidePrivateData() throws Exception {
        String farm = body("/api/farms/" + greenValley + "?" + PUNE);
        assertEquals("DELIVERABLE", JsonPath.read(farm, "$.deliveryStatus"));
        assertEquals("Village, District, State", JsonPath.read(farm, "$.location"));
        for (String secret : new String[]{"Street", "aadhaar", "@example", "555-0100", "latitude", "411001"}) {
            assertEquals(-1, farm.indexOf(secret), secret);
        }
        fetch("/api/farms/" + greenValley + "?" + DELHI)
                .andExpect(jsonPath("$.deliveryStatus", is("OUT_OF_RANGE")));
        fetch("/api/farms/" + unmapped + "?" + PUNE).andExpect(jsonPath("$.deliveryStatus", is("UNKNOWN")));
        fetch("/api/farms/" + suspended).andExpect(status().isNotFound());
        fetch("/api/farms/" + UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    void catalogContainsOnlyThatFarmsProduceWithSoldOutLast() throws Exception {
        fetch("/api/farms/" + greenValley + "/products")
                .andExpect(jsonPath("$.items[*].name", contains("Cherry Tomatoes", "Onions")))
                .andExpect(jsonPath("$.items[*].farmId", everyItem(is(greenValley.toString()))))
                .andExpect(jsonPath("$.items[1].stockQuantity", is(0)))
                .andExpect(jsonPath("$.items[0].location", is("Village, District, State")));
        fetch("/api/farms/" + greenValley + "/products?size=1&page=1")
                .andExpect(jsonPath("$.items[*].name", contains("Onions")))
                .andExpect(jsonPath("$.totalItems", is(2)));
        fetch("/api/farms/" + greenValley + "/products?q=cherry")
                .andExpect(jsonPath("$.items", hasSize(1)));
        fetch("/api/farms/" + suspended + "/products").andExpect(status().isNotFound());
    }

    @Test
    void deliveryCheckCoversEveryRequestedFarm() throws Exception {
        fetch("/api/farms/delivery-check?farmIds=" + greenValley + "," + delhiFarm + "," + unmapped + ","
                + suspended + "&" + PUNE)
                .andExpect(jsonPath("$[*].deliveryStatus",
                        contains("DELIVERABLE", "OUT_OF_RANGE", "UNKNOWN", "UNAVAILABLE")));
    }

    @Test
    void discoveryIsReadOnlyAndRoleRulesStillApply() throws Exception {
        mvc.perform(post("/api/farms/discover")).andExpect(status().isForbidden());
        mvc.perform(get("/api/farmer/products")).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/orders")).andExpect(status().isForbidden());
        String consumer = consumerToken();
        mvc.perform(get("/api/farmer/products").header("Authorization", consumer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/products")).andExpect(status().isOk());
    }

    @Test
    void checkoutEnforcesCoverageAndLeavesStockUntouchedWhenRefused() throws Exception {
        String consumer = consumerToken();
        placeOrder(consumer, "18.5204", "73.8567", tomatoes, delhiMango)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("Mango")))
                .andExpect(jsonPath("$.message", not(containsString("Cherry Tomatoes"))));
        placeOrder(consumer, "null", "null", tomatoes).andExpect(status().isBadRequest());
        assertEquals(10, stock(tomatoes));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM orders", Integer.class));

        jdbc.update("UPDATE users SET status = 'SUSPENDED' WHERE email = 'green-valley@example.test'");
        placeOrder(consumer, "18.5204", "73.8567", tomatoes).andExpect(status().isConflict());
    }

    @Test
    void orderFlowsFromFarmCatalogThroughRiderAssignment() throws Exception {
        String consumer = consumerToken();
        UUID mango = jdbc.queryForObject("SELECT id FROM products WHERE name = 'Alphonso Mango'", UUID.class);
        String order = placeOrder(consumer, "18.5204", "73.8567", tomatoes, mango)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount", is(80.0)))
                .andReturn().getResponse().getContentAsString();
        assertEquals(8, stock(tomatoes));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(DISTINCT farmer_id) FROM order_items", Integer.class));

        UUID farmerOrder = jdbc.queryForObject("""
                SELECT fo.id FROM farmer_orders fo JOIN order_items oi ON oi.id = fo.order_item_id
                WHERE oi.product_id = ?""", UUID.class, tomatoes);
        UUID rider = user("rider@example.test", "DELIVERY_PARTNER", "ACTIVE");
        jdbc.update("INSERT INTO delivery_partner_profiles (user_id, online_status) VALUES (?, 'ONLINE')", rider);
        jdbc.update("INSERT INTO rider_locations (partner_id, latitude, longitude) VALUES (?, 18.61, 73.90)", rider);
        for (String next : new String[]{"ACCEPTED", "PREPARING", "READY_FOR_PICKUP"}) {
            mvc.perform(patch("/api/farmer/orders/" + farmerOrder)
                    .header("Authorization", token("green-valley@example.test"))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"" + next + "\"}"))
                    .andExpect(status().isOk());
        }
        UUID offer = jdbc.queryForObject(
                "SELECT id FROM dispatch_offers WHERE farmer_order_id = ? AND status = 'OPEN'", UUID.class, farmerOrder);
        mvc.perform(patch("/api/delivery/offers/" + offer + "/accept")
                .header("Authorization", token("rider@example.test"))).andExpect(status().is2xxSuccessful());
        assertEquals("RIDER_ASSIGNED", jdbc.queryForObject(
                "SELECT status FROM delivery_jobs WHERE farmer_order_id = ?", String.class, farmerOrder));
        mvc.perform(get("/api/orders/" + JsonPath.read(order, "$.id") + "/tracking")
                .header("Authorization", consumer)).andExpect(status().isOk());
    }

    @Test
    void farmerListingAppearsInDiscoveryAndRemovalHidesIt() throws Exception {
        String farmer = token("hilltop-100%-organic@example.test");
        String created = mvc.perform(post("/api/farmer/products").header("Authorization", farmer)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name":"Basmati Rice","category":"grains","price":90,"unit":"kg","stockQuantity":3}
                                """))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        fetch("/api/farms/discover?q=basmati&" + PUNE).andExpect(jsonPath("$.items", hasSize(1)));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/farmer/products/" + JsonPath.read(created, "$.id"))
                .header("Authorization", farmer)).andExpect(status().is2xxSuccessful());
        fetch("/api/farms/discover?q=basmati&" + PUNE).andExpect(jsonPath("$.items", empty()));
    }

    @Test
    void adminApprovalMakesAFarmDiscoverable() throws Exception {
        user("admin@example.test", "ADMIN", "ACTIVE");
        UUID farmer = jdbc.queryForObject("SELECT farmer_id FROM farms WHERE id = ?", UUID.class, greenValley);
        jdbc.update("UPDATE farmers SET approval_status = 'PENDING' WHERE id = ?", farmer);
        fetch("/api/farms/" + greenValley).andExpect(status().isNotFound());
        mvc.perform(patch("/api/admin/farmers/" + farmer + "/approve")
                .header("Authorization", token("admin@example.test"))).andExpect(status().isOk());
        fetch("/api/farms/" + greenValley).andExpect(status().isOk());
    }

    private ResultActions fetch(String url) throws Exception {
        String[] parts = url.split("\\?", 2);
        var request = get(java.net.URI.create(parts[0]));
        if (parts.length == 2) {
            for (String pair : parts[1].split("&")) {
                String[] entry = pair.split("=", 2);
                request.param(entry[0], entry[1]);
            }
        }
        return mvc.perform(request);
    }

    private String body(String url) throws Exception {
        return fetch(url).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private ResultActions placeOrder(String token, String latitude, String longitude, UUID... products)
            throws Exception {
        String items = java.util.Arrays.stream(products)
                .map(id -> "{\"productId\":\"" + id + "\",\"quantity\":2}")
                .collect(java.util.stream.Collectors.joining(","));
        return mvc.perform(post("/api/orders").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryAddress\":\"12 MG Road, Pune\",\"items\":[" + items + "],\"deliveryLatitude\":"
                        + latitude + ",\"deliveryLongitude\":" + longitude + "}"));
    }

    private int stock(UUID product) {
        return jdbc.queryForObject("SELECT stock_quantity FROM products WHERE id = ?", Integer.class, product);
    }

    private String consumerToken() {
        user("consumer@example.test", "CONSUMER", "ACTIVE");
        return token("consumer@example.test");
    }

    private String token(String email) {
        return "Bearer " + jwt.issueToken(users.findByEmailIgnoreCase(email).orElseThrow());
    }

    private UUID user(String email, String role, String accountStatus) {
        return jdbc.queryForObject("""
                INSERT INTO users (name, email, password_hash, role, status, phone)
                VALUES ('Test User', ?, 'x', ?, ?, '555-0100') RETURNING id""",
                UUID.class, email, role, accountStatus);
    }

    private UUID farm(String name, Double latitude, Double longitude, String accountStatus) {
        UUID owner = user(name.toLowerCase().replace(' ', '-') + "@example.test", "FARMER", accountStatus);
        UUID farmer = jdbc.queryForObject("""
                INSERT INTO farmers (user_id, approval_status, farm_name, farm_address, village, district, state, pincode)
                VALUES (?, ?, ?, '1 Secret Street', 'Village', 'District', 'State', '411001') RETURNING id""",
                UUID.class, owner, accountStatus, name);
        return jdbc.queryForObject("""
                INSERT INTO farms (farmer_id, farm_name, location, latitude, longitude)
                VALUES (?, ?, '1 Secret Street, Village, District, State, 411001', ?, ?) RETURNING id""",
                UUID.class, farmer, name, latitude, longitude);
    }

    private UUID product(UUID farm, String name, String category, int stock, String productStatus) {
        return jdbc.queryForObject("""
                INSERT INTO products (farm_id, name, category, price, unit, stock_quantity, status)
                VALUES (?, ?, ?, 20, 'kg', ?, ?) RETURNING id""",
                UUID.class, farm, name, category, stock, productStatus);
    }
}
