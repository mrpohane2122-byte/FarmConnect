package com.farmconnect.orders;

import com.farmconnect.farmer.FarmerProfile;
import com.farmconnect.farmer.FarmerProfileRepository;
import com.farmconnect.delivery.DeliveryCoverageService;
import com.farmconnect.delivery.DeliveryDispatchService;
import com.farmconnect.realtime.RealtimeEventPublisher;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class OrderService {
    private final JdbcTemplate jdbc;
    private final FarmerProfileRepository farmers;
    private final DeliveryDispatchService deliveries;
    private final DeliveryCoverageService coverage;
    private final RealtimeEventPublisher events;

    public OrderService(
            JdbcTemplate jdbc,
            FarmerProfileRepository farmers,
            DeliveryDispatchService deliveries,
            DeliveryCoverageService coverage,
            RealtimeEventPublisher events) {
        this.jdbc = jdbc;
        this.farmers = farmers;
        this.deliveries = deliveries;
        this.coverage = coverage;
        this.events = events;
    }
    @Transactional
    public OrderResponse place(UserAccount user, OrderRequest request) {
        if (user.getRole() != UserRole.CONSUMER || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An active consumer account is required");
        }
        if ((request.deliveryLatitude() == null) != (request.deliveryLongitude() == null)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Provide both delivery latitude and longitude");
        }
        LocalDate today = LocalDate.now();
        LocalDate deliveryDate = request.scheduledDeliveryDate();
        DeliveryTimeSlot deliveryTimeSlot = request.deliveryTimeSlot();
        if (deliveryDate == null && deliveryTimeSlot == null) {
            deliveryDate = today;
            deliveryTimeSlot = DeliveryTimeSlot.ASAP;
        } else if (deliveryDate == null || deliveryTimeSlot == null || deliveryTimeSlot == DeliveryTimeSlot.ASAP) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose both a delivery date and time slot");
        }
        if (deliveryTimeSlot != DeliveryTimeSlot.ASAP && (deliveryDate.isBefore(today)
                || deliveryDate.isAfter(today.plusDays(30)))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Choose a delivery date within the next 30 days");
        }

        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        for (OrderItemRequest item : request.items()) {
            quantities.merge(item.productId(), item.quantity(), Math::addExact);
        }

        List<LockedProduct> selected = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<UUID, Integer> entry : quantities.entrySet()) {
            List<LockedProduct> matches = jdbc.query("""
                    SELECT p.id, p.farm_id, f.farmer_id, p.name, p.price, p.stock_quantity,
                           f.latitude AS farm_latitude, f.longitude AS farm_longitude
                    FROM products p
                    JOIN farms f ON f.id = p.farm_id
                    JOIN farmers fm ON fm.id = f.farmer_id AND fm.approval_status = 'ACTIVE'
                    JOIN users owner ON owner.id = fm.user_id AND owner.status = 'ACTIVE'
                    WHERE p.id = ? AND p.status = 'ACTIVE'
                    FOR UPDATE OF p
                    """, this::mapLockedProduct, entry.getKey());
            if (matches.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A selected product is no longer available");
            }
            LockedProduct product = matches.get(0);
            if (product.stockQuantity() < entry.getValue()) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, product.name() + " has only " + product.stockQuantity() + " available");
            }
            selected.add(new LockedProduct(
                    product.id(), product.farmId(), product.farmerId(), product.name(),
                    product.price(), product.stockQuantity(), entry.getValue(),
                    product.farmLatitude(), product.farmLongitude()));
            total = total.add(product.price().multiply(BigDecimal.valueOf(entry.getValue())));
        }

        requireDeliverable(selected, request);

        UUID orderId = UUID.randomUUID();
        PlacedOrder placedOrder = jdbc.queryForObject("""
                INSERT INTO orders (
                    id, user_id, total_amount, delivery_address, scheduled_delivery_date,
                    delivery_time_slot, delivery_latitude, delivery_longitude,
                    status, payment_status, payment_method)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', 'PENDING', 'COD')
                RETURNING id, order_number
                """, (result, row) -> new PlacedOrder(
                result.getObject("id", UUID.class), result.getString("order_number")),
                orderId, user.getId(), total, request.deliveryAddress().trim(),
                deliveryDate, deliveryTimeSlot.name(), request.deliveryLatitude(), request.deliveryLongitude());

        for (LockedProduct product : selected) {
            UUID orderItemId = UUID.randomUUID();
            BigDecimal subtotal = product.price().multiply(BigDecimal.valueOf(product.quantity()));
            jdbc.update("""
                    INSERT INTO order_items (id, order_id, product_id, farmer_id, quantity, price, subtotal)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, orderItemId, orderId, product.id(), product.farmerId(),
                    product.quantity(), product.price(), subtotal);
            UUID farmerOrderId = jdbc.queryForObject("""
                    INSERT INTO farmer_orders (order_item_id, farmer_id, status)
                    VALUES (?, ?, 'PENDING')
                    RETURNING id
                    """, UUID.class, orderItemId, product.farmerId());
            int stockUpdated = jdbc.update("""
                    UPDATE products
                    SET stock_quantity = stock_quantity - ?,
                        status = CASE WHEN stock_quantity - ? = 0 THEN 'SOLD_OUT' ELSE status END
                    WHERE id = ? AND status = 'ACTIVE' AND stock_quantity >= ?
                    """, product.quantity(), product.quantity(), product.id(), product.quantity());
            if (stockUpdated != 1) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, product.name() + " no longer has enough available quantity");
            }
            UUID farmerUserId = jdbc.queryForObject(
                    "SELECT user_id FROM farmers WHERE id = ?", UUID.class, product.farmerId());
            createNotification(
                    farmerUserId,
                    orderId,
                    farmerOrderId,
                    "New order " + placedOrder.orderNumber(),
                    user.getName() + " ordered " + product.name() + " × " + product.quantity()
                            + " for ₹" + subtotal + ". Delivery to " + request.deliveryAddress().trim() + ".");
            int remainingStock = product.stockQuantity() - product.quantity();
            if (product.stockQuantity() > 5 && remainingStock <= 5) {
                createNotification(
                        farmerUserId,
                        orderId,
                        farmerOrderId,
                        remainingStock == 0 ? "Out of stock: " + product.name() : "Low inventory: " + product.name(),
                        remainingStock == 0
                                ? product.name() + " is now out of stock."
                                : product.name() + " has only " + remainingStock + " available.");
            }
        }

        jdbc.update("""
                INSERT INTO order_tracking (order_id, previous_status, current_status, updated_by, remarks)
                VALUES (?, NULL, 'PENDING', ?, 'Consumer placed order')
                """, orderId, user.getId());
        createNotification(
                user.getId(), orderId, null, "Order placed " + placedOrder.orderNumber(),
                "Your order was sent to the farmer for confirmation. Delivery is scheduled for "
                        + deliveryDate + " (" + deliveryTimeSlot.displayName() + ").");

        return new OrderResponse(
                orderId, placedOrder.orderNumber(), total, "PENDING", "PENDING", "COD", Instant.now(),
                deliveryDate, deliveryTimeSlot.name());
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> consumerOrders(UserAccount user) {
        return jdbc.query("""
                SELECT id, order_number, total_amount, status, payment_status, payment_method, ordered_at,
                       scheduled_delivery_date, delivery_time_slot
                FROM orders
                WHERE user_id = ?
                  AND ordered_at >= CURRENT_TIMESTAMP - INTERVAL '30 days'
                ORDER BY ordered_at DESC
                """, (result, row) -> new OrderResponse(
                result.getObject("id", UUID.class),
                result.getString("order_number"),
                result.getBigDecimal("total_amount"),
                result.getString("status"),
                result.getString("payment_status"),
                result.getString("payment_method"),
                result.getTimestamp("ordered_at").toInstant(),
                result.getObject("scheduled_delivery_date", LocalDate.class),
                result.getString("delivery_time_slot")), user.getId());
    }

    @Transactional(readOnly = true)
    public List<FarmerOrderResponse> farmerOrders(UserAccount user) {
        FarmerProfile farmer = requireActiveFarmer(user);
        return jdbc.query("""
                SELECT fo.id AS farmer_order_id, o.id AS order_id, o.order_number, farmer.farm_name,
                       o.ordered_at,
                       o.delivery_address, u.name AS consumer_name, u.phone AS consumer_phone,
                       p.name AS product_name, p.category AS product_category, p.unit,
                       oi.quantity, oi.price, oi.subtotal, fo.status, fo.rejection_reason,
                       fo.tracking_number, fo.courier_partner, fo.expected_delivery_date,
                       fo.payment_status, fo.updated_at, fo.delivered_at,
                       o.scheduled_delivery_date, o.delivery_time_slot, partner.name AS delivery_partner_name,
                       o.payment_method, o.payment_status AS order_payment_status
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN users u ON u.id = o.user_id
                JOIN products p ON p.id = oi.product_id
                JOIN farmers farmer ON farmer.id = fo.farmer_id
                LEFT JOIN delivery_jobs dj ON dj.farmer_order_id = fo.id
                LEFT JOIN users partner ON partner.id = dj.partner_id
                WHERE fo.farmer_id = ?
                ORDER BY o.ordered_at DESC
                """, (result, row) -> new FarmerOrderResponse(
                result.getObject("farmer_order_id", UUID.class),
                result.getObject("order_id", UUID.class),
                result.getString("order_number"),
                result.getString("farm_name"),
                result.getTimestamp("ordered_at").toInstant(),
                result.getString("consumer_name"),
                result.getString("consumer_phone"),
                result.getString("delivery_address"),
                result.getString("product_name"),
                result.getString("product_category"),
                result.getInt("quantity"),
                result.getString("unit"),
                result.getBigDecimal("price"),
                result.getBigDecimal("subtotal"),
                result.getString("status"),
                result.getString("rejection_reason"),
                result.getString("tracking_number"),
                result.getString("courier_partner"),
                result.getObject("expected_delivery_date", LocalDate.class),
                result.getString("payment_method"),
                result.getString("payment_status"),
                result.getTimestamp("updated_at").toInstant(),
                result.getTimestamp("delivered_at") == null
                        ? null : result.getTimestamp("delivered_at").toInstant(),
                result.getObject("scheduled_delivery_date", LocalDate.class),
                result.getString("delivery_time_slot"),
                result.getString("delivery_partner_name")), farmer.getId());
    }

    @Transactional
    public FarmerOrderResponse updateFarmerOrder(
            UserAccount user, UUID farmerOrderId, FarmerOrderUpdateRequest request) {
        FarmerProfile farmer = requireActiveFarmer(user);
        FarmerOrderState current = jdbc.query("""
                SELECT fo.id AS farmer_order_id, fo.status, fo.order_item_id, oi.order_id,
                       oi.product_id, oi.quantity, oi.subtotal, o.order_number,
                       o.user_id AS consumer_id, p.name AS product_name
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                WHERE fo.id = ? AND fo.farmer_id = ?
                FOR UPDATE OF fo, p
                """, (result, row) -> new FarmerOrderState(
                result.getObject("farmer_order_id", UUID.class),
                result.getString("status"),
                result.getObject("order_item_id", UUID.class),
                result.getObject("order_id", UUID.class),
                result.getObject("product_id", UUID.class),
                result.getInt("quantity"),
                result.getBigDecimal("subtotal"),
                result.getString("order_number"),
                result.getObject("consumer_id", UUID.class),
                result.getString("product_name")), farmerOrderId, farmer.getId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));

        validateTransition(current.status(), request.status());
        String rejectionReason = null;
        if (request.status() == FarmerOrderStatus.REJECTED) {
            rejectionReason = validateRejection(request);
        }
        if (request.status() == FarmerOrderStatus.SHIPPED
                && (isBlank(request.trackingNumber()) || isBlank(request.courierPartner())
                || request.expectedDeliveryDate() == null)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Tracking number, courier, and expected delivery date are required");
        }

        jdbc.update("""
                UPDATE farmer_orders
                SET status = ?, rejection_reason = ?, tracking_number = COALESCE(?, tracking_number),
                    courier_partner = COALESCE(?, courier_partner),
                    expected_delivery_date = COALESCE(?, expected_delivery_date),
                    updated_at = CURRENT_TIMESTAMP,
                    delivered_at = CASE WHEN ? = 'DELIVERED' THEN CURRENT_TIMESTAMP ELSE delivered_at END,
                    response_time = CASE WHEN ? IN ('ACCEPTED', 'REJECTED')
                                         THEN COALESCE(response_time, CURRENT_TIMESTAMP) ELSE response_time END
                WHERE id = ?
                """,
                request.status().name(), rejectionReason, nullableTrim(request.trackingNumber()),
                nullableTrim(request.courierPartner()), request.expectedDeliveryDate(),
                request.status().name(), request.status().name(), farmerOrderId);

        if (request.status() == FarmerOrderStatus.REJECTED || request.status() == FarmerOrderStatus.CANCELLED) {
            jdbc.update("""
                    UPDATE products
                    SET stock_quantity = stock_quantity + ?,
                        status = CASE
                            WHEN status = 'SOLD_OUT' THEN 'ACTIVE'
                            ELSE status
                        END
                    WHERE id = ?
                    """, current.quantity(), current.productId());
        }

        String message = customerStatusMessage(request.status(), current.productName());
        jdbc.update("""
                INSERT INTO order_tracking (order_id, previous_status, current_status, updated_by, remarks)
                VALUES (?, ?, ?, ?, ?)
                """, current.orderId(), current.status(), request.status().name(), user.getId(), message);
        createNotification(
                current.consumerId(), current.orderId(), farmerOrderId,
                "Order " + current.orderNumber() + " " + request.status().displayName(), message);
        if (request.status() == FarmerOrderStatus.READY_FOR_PICKUP) {
            deliveries.beginSearch(farmerOrderId, user.getId());
        }
        String aggregateStatus = aggregateOrderStatus(current.orderId());
        jdbc.update("""
                UPDATE orders
                SET status = ?, updated_at = CURRENT_TIMESTAMP,
                    delivered_at = CASE WHEN ? = 'DELIVERED' THEN COALESCE(delivered_at, CURRENT_TIMESTAMP)
                                        ELSE delivered_at END
                WHERE id = ?
                """, aggregateStatus, aggregateStatus, current.orderId());
        return farmerOrders(user).stream()
                .filter(order -> order.farmerOrderId().equals(farmerOrderId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @Transactional
    public void markPaymentReceived(UserAccount user, UUID farmerOrderId) {
        FarmerProfile farmer = requireActiveFarmer(user);
        FarmerOrderPayment payment = jdbc.query("""
                SELECT fo.status, fo.payment_status, o.id AS order_id, o.payment_method, o.user_id AS consumer_id,
                       o.order_number
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                WHERE fo.id = ? AND fo.farmer_id = ?
                FOR UPDATE OF fo
                """, (result, row) -> new FarmerOrderPayment(
                result.getString("status"),
                result.getString("payment_status"),
                result.getObject("order_id", UUID.class),
                result.getString("payment_method"),
                result.getObject("consumer_id", UUID.class),
                result.getString("order_number")), farmerOrderId, farmer.getId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (!"DELIVERED".equals(payment.status()) || !"COD".equals(payment.paymentMethod())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Confirm cash-on-delivery payment only after delivery");
        }
        if ("COMPLETED".equals(payment.paymentStatus())) {
            return;
        }

        jdbc.update("UPDATE farmer_orders SET payment_status = 'COMPLETED', updated_at = CURRENT_TIMESTAMP WHERE id = ?",
                farmerOrderId);
        jdbc.update("""
                UPDATE orders
                SET payment_status = CASE
                    WHEN NOT EXISTS (
                        SELECT 1 FROM farmer_orders fo
                        JOIN order_items oi ON oi.id = fo.order_item_id
                        WHERE oi.order_id = ? AND fo.payment_status <> 'COMPLETED'
                    ) THEN 'COMPLETED'
                    ELSE 'PENDING'
                END,
                updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, payment.orderId(), payment.orderId());
        String message = "The farmer confirmed cash payment for order " + payment.orderNumber() + ".";
        createNotification(
                payment.consumerId(), payment.orderId(), farmerOrderId,
                "Payment received", message);
        createNotification(
                user.getId(), payment.orderId(), farmerOrderId,
                "Payment recorded", "COD payment for order " + payment.orderNumber() + " was marked received.");
    }

    @Transactional(readOnly = true)
    public FarmerAnalyticsResponse farmerAnalytics(UserAccount user) {
        FarmerProfile farmer = requireActiveFarmer(user);
        FarmerAnalyticsResponse analytics = jdbc.queryForObject("""
                SELECT
                    COALESCE(SUM(oi.subtotal) FILTER (WHERE fo.status = 'DELIVERED'
                        AND fo.payment_status = 'COMPLETED'), 0) AS total_revenue,
                    COALESCE(SUM(oi.subtotal) FILTER (WHERE fo.status = 'DELIVERED'
                        AND fo.payment_status = 'COMPLETED' AND fo.delivered_at::date = CURRENT_DATE), 0) AS today_revenue,
                    COALESCE(SUM(oi.subtotal) FILTER (WHERE fo.status = 'DELIVERED'
                        AND fo.payment_status = 'COMPLETED'
                        AND date_trunc('month', fo.delivered_at) = date_trunc('month', CURRENT_DATE)), 0) AS monthly_revenue,
                    COALESCE(SUM(oi.subtotal) FILTER (WHERE fo.status = 'DELIVERED'
                        AND fo.payment_status = 'COMPLETED'
                        AND date_trunc('year', fo.delivered_at) = date_trunc('year', CURRENT_DATE)), 0) AS yearly_revenue,
                    COALESCE(SUM(oi.subtotal) FILTER (WHERE fo.status = 'DELIVERED'
                        AND fo.payment_status = 'PENDING'), 0) AS pending_payments,
                    COUNT(*) FILTER (WHERE fo.status = 'PENDING') AS pending_orders,
                    COUNT(DISTINCT o.id) FILTER (WHERE fo.status = 'DELIVERED') AS delivered_orders
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                WHERE fo.farmer_id = ?
                """, (result, row) -> new FarmerAnalyticsResponse(
                result.getBigDecimal("total_revenue"),
                result.getBigDecimal("today_revenue"),
                result.getBigDecimal("monthly_revenue"),
                result.getBigDecimal("yearly_revenue"),
                result.getBigDecimal("pending_payments"),
                result.getLong("pending_orders"),
                result.getLong("delivered_orders"),
                0, List.of(), List.of(), List.of()), farmer.getId());
        Long lowStockProducts = jdbc.queryForObject("""
                SELECT COUNT(*) FROM products p
                JOIN farms f ON f.id = p.farm_id
                WHERE f.farmer_id = ? AND p.status <> 'INACTIVE' AND p.stock_quantity <= 5
                """, Long.class, farmer.getId());
        List<SalesPoint> dailySales = jdbc.query("""
                SELECT to_char(day, 'Dy') AS label, COALESCE(SUM(oi.subtotal), 0) AS revenue
                FROM generate_series(CURRENT_DATE - 6, CURRENT_DATE, INTERVAL '1 day') AS sales_day(day)
                LEFT JOIN farmer_orders fo ON fo.farmer_id = ?
                    AND fo.status = 'DELIVERED' AND fo.payment_status = 'COMPLETED'
                    AND fo.delivered_at::date = day::date
                LEFT JOIN order_items oi ON oi.id = fo.order_item_id
                GROUP BY day
                ORDER BY day
                """, (result, row) -> new SalesPoint(
                result.getString("label"), result.getBigDecimal("revenue")), farmer.getId());
        List<SalesPoint> monthlySales = jdbc.query("""
                SELECT to_char(month, 'Mon YY') AS label, COALESCE(SUM(oi.subtotal), 0) AS revenue
                FROM generate_series(
                    date_trunc('month', CURRENT_DATE) - INTERVAL '11 months',
                    date_trunc('month', CURRENT_DATE),
                    INTERVAL '1 month') AS sales_month(month)
                LEFT JOIN farmer_orders fo ON fo.farmer_id = ?
                    AND fo.status = 'DELIVERED' AND fo.payment_status = 'COMPLETED'
                    AND date_trunc('month', fo.delivered_at) = month
                LEFT JOIN order_items oi ON oi.id = fo.order_item_id
                GROUP BY month
                ORDER BY month
                """, (result, row) -> new SalesPoint(
                result.getString("label"), result.getBigDecimal("revenue")), farmer.getId());
        List<TopCrop> topSellingCrops = jdbc.query("""
                SELECT p.name, COALESCE(SUM(oi.subtotal), 0) AS revenue
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN products p ON p.id = oi.product_id
                WHERE fo.farmer_id = ? AND fo.status = 'DELIVERED' AND fo.payment_status = 'COMPLETED'
                GROUP BY p.id, p.name
                ORDER BY SUM(oi.subtotal) DESC, p.name
                LIMIT 5
                """, (result, row) -> new TopCrop(
                result.getString("name"), result.getBigDecimal("revenue")), farmer.getId());
        return new FarmerAnalyticsResponse(
                analytics.totalRevenue(), analytics.todayRevenue(), analytics.monthlyRevenue(),
                analytics.yearlyRevenue(), analytics.pendingPayments(), analytics.pendingOrders(),
                analytics.deliveredOrders(), lowStockProducts == null ? 0 : lowStockProducts,
                dailySales, monthlySales, topSellingCrops);
    }

    @Transactional(readOnly = true)
    public ConsumerOrderDetails consumerOrderDetails(UserAccount user, UUID orderId) {
        List<OrderResponse> orders = jdbc.query("""
                SELECT id, order_number, total_amount, status, payment_status, payment_method, ordered_at,
                       scheduled_delivery_date, delivery_time_slot
                FROM orders
                WHERE id = ? AND user_id = ?
                """, (result, row) -> new OrderResponse(
                result.getObject("id", UUID.class),
                result.getString("order_number"),
                result.getBigDecimal("total_amount"),
                result.getString("status"),
                result.getString("payment_status"),
                result.getString("payment_method"),
                result.getTimestamp("ordered_at").toInstant(),
                result.getObject("scheduled_delivery_date", LocalDate.class),
                result.getString("delivery_time_slot")), orderId, user.getId());
        if (orders.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        }
        List<ConsumerOrderItemResponse> items = jdbc.query("""
                SELECT p.farm_id, f.farm_name, p.name, p.category, p.unit, oi.quantity, oi.price, oi.subtotal,
                       fo.status, fo.tracking_number, fo.courier_partner, fo.expected_delivery_date, fo.delivered_at,
                       partner.name AS delivery_partner_name, partner.phone AS delivery_partner_phone,
                       r.rating AS review_rating, r.review_text
                FROM order_items oi
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                JOIN farmer_orders fo ON fo.order_item_id = oi.id
                LEFT JOIN delivery_jobs dj ON dj.farmer_order_id = fo.id
                LEFT JOIN users partner ON partner.id = dj.partner_id
                LEFT JOIN reviews r ON r.farm_id = p.farm_id AND r.user_id = ?
                WHERE oi.order_id = ?
                ORDER BY p.name
                """, (result, row) -> new ConsumerOrderItemResponse(
                result.getObject("farm_id", UUID.class),
                result.getString("farm_name"),
                result.getString("name"),
                result.getString("category"),
                result.getString("unit"),
                result.getInt("quantity"),
                result.getBigDecimal("price"),
                result.getBigDecimal("subtotal"),
                result.getString("status"),
                result.getString("tracking_number"),
                result.getString("courier_partner"),
                result.getObject("expected_delivery_date", LocalDate.class),
                result.getTimestamp("delivered_at") == null
                        ? null : result.getTimestamp("delivered_at").toInstant(),
                result.getString("delivery_partner_name"),
                result.getString("delivery_partner_phone"),
                result.getObject("review_rating", Integer.class),
                result.getString("review_text")), user.getId(), orderId);
        List<TrackingEvent> tracking = jdbc.query("""
                SELECT current_status, remarks, "timestamp"
                FROM order_tracking
                WHERE order_id = ?
                ORDER BY "timestamp" ASC
                """, (result, row) -> new TrackingEvent(
                result.getString("current_status"),
                result.getString("remarks"),
                result.getTimestamp("timestamp").toInstant()), orderId);
        return new ConsumerOrderDetails(orders.get(0), items, tracking);
    }

    @Transactional(readOnly = true)
    public List<AdminOrderResponse> adminOrders() {
        return jdbc.query("""
                SELECT o.id AS order_id, o.order_number, o.ordered_at, o.status AS order_status,
                       o.total_amount, o.payment_method, o.payment_status AS order_payment_status,
                       u.name AS consumer_name, u.phone AS consumer_phone, o.delivery_address,
                       fo.id AS farmer_order_id, fo.status AS item_status, fo.payment_status,
                       fo.tracking_number, fo.courier_partner, fo.expected_delivery_date,
                       o.scheduled_delivery_date, o.delivery_time_slot, partner.name AS delivery_partner_name,
                       p.name AS product_name, oi.quantity, oi.price, oi.subtotal
                FROM orders o
                JOIN users u ON u.id = o.user_id
                JOIN order_items oi ON oi.order_id = o.id
                JOIN farmer_orders fo ON fo.order_item_id = oi.id
                JOIN products p ON p.id = oi.product_id
                LEFT JOIN delivery_jobs dj ON dj.farmer_order_id = fo.id
                LEFT JOIN users partner ON partner.id = dj.partner_id
                ORDER BY o.ordered_at DESC, o.order_number
                """, (result, row) -> new AdminOrderResponse(
                result.getObject("order_id", UUID.class),
                result.getString("order_number"),
                result.getTimestamp("ordered_at").toInstant(),
                result.getString("order_status"),
                result.getBigDecimal("total_amount"),
                result.getString("payment_method"),
                result.getString("order_payment_status"),
                result.getString("consumer_name"),
                result.getString("consumer_phone"),
                result.getString("delivery_address"),
                result.getString("product_name"),
                result.getInt("quantity"),
                result.getBigDecimal("price"),
                result.getBigDecimal("subtotal"),
                result.getString("item_status"),
                result.getString("payment_status"),
                result.getString("tracking_number"),
                result.getString("courier_partner"),
                result.getObject("expected_delivery_date", LocalDate.class),
                result.getObject("scheduled_delivery_date", LocalDate.class),
                result.getString("delivery_time_slot"),
                result.getString("delivery_partner_name")));
    }

    @Transactional(readOnly = true)
    public List<DeliveryJobResponse> availableDeliveryJobs(UserAccount user) {
        requireActiveDeliveryPartner(user);
        return jdbc.query("""
                SELECT fo.id AS farmer_order_id, o.order_number, 'AVAILABLE' AS status,
                       o.scheduled_delivery_date, o.delivery_time_slot,
                       f.farm_name, f.location AS pickup_address, NULL::text AS consumer_name,
                       NULL::text AS consumer_phone, NULL::text AS delivery_address,
                       p.name AS product_name, oi.quantity, p.unit, oi.subtotal AS cod_amount,
                       NULL::text AS partner_name, NULL::text AS partner_phone
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                WHERE fo.status = 'READY_FOR_PICKUP'
                  AND NOT EXISTS (
                      SELECT 1 FROM delivery_jobs dj WHERE dj.farmer_order_id = fo.id
                  )
                ORDER BY o.scheduled_delivery_date, o.delivery_time_slot, o.ordered_at
                """, this::mapDeliveryJob);
    }

    @Transactional(readOnly = true)
    public List<DeliveryJobResponse> deliveryPartnerJobs(UserAccount user) {
        requireActiveDeliveryPartner(user);
        return jdbc.query("""
                SELECT fo.id AS farmer_order_id, o.order_number, dj.status,
                       o.scheduled_delivery_date, o.delivery_time_slot,
                       f.farm_name, f.location AS pickup_address, customer.name AS consumer_name,
                       customer.phone AS consumer_phone, o.delivery_address,
                       p.name AS product_name, oi.quantity, p.unit, oi.subtotal AS cod_amount,
                       partner.name AS partner_name, partner.phone AS partner_phone
                FROM delivery_jobs dj
                JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                JOIN users customer ON customer.id = o.user_id
                JOIN users partner ON partner.id = dj.partner_id
                WHERE dj.partner_id = ?
                ORDER BY CASE dj.status WHEN 'DELIVERED' THEN 1 ELSE 0 END,
                         o.scheduled_delivery_date, o.delivery_time_slot, dj.assigned_at DESC
                """, this::mapDeliveryJob, user.getId());
    }

    @Transactional
    public DeliveryJobResponse claimDeliveryJob(UserAccount user, UUID farmerOrderId) {
        requireActiveDeliveryPartner(user);
        throw new ResponseStatusException(
                HttpStatus.CONFLICT, "Accept an active proximity-based dispatch offer instead");
    }

    @Transactional
    public DeliveryJobResponse updateDeliveryJob(
            UserAccount user, UUID farmerOrderId, DeliveryJobUpdateRequest request) {
        requireActiveDeliveryPartner(user);
        throw new ResponseStatusException(
                HttpStatus.CONFLICT, "Delivery updates require the OTP-secured status endpoint");
    }

    private DeliveryJobState loadDeliveryJobState(UUID farmerOrderId, UUID partnerId) {
        return jdbc.query("""
                SELECT dj.status, o.id AS order_id, o.order_number, o.user_id AS consumer_id,
                       f.user_id AS farmer_user_id, p.name AS product_name, o.scheduled_delivery_date
                FROM delivery_jobs dj
                JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farmers f ON f.id = fo.farmer_id
                WHERE dj.farmer_order_id = ? AND dj.partner_id = ?
                """, this::mapDeliveryJobState, farmerOrderId, partnerId)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery job not found"));
    }

    private DeliveryJobState loadDeliveryJobStateForUpdate(UUID farmerOrderId, UUID partnerId) {
        return jdbc.query("""
                SELECT dj.status, o.id AS order_id, o.order_number, o.user_id AS consumer_id,
                       f.user_id AS farmer_user_id, p.name AS product_name, o.scheduled_delivery_date
                FROM delivery_jobs dj
                JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farmers f ON f.id = fo.farmer_id
                WHERE dj.farmer_order_id = ? AND dj.partner_id = ?
                FOR UPDATE OF dj, fo
                """, this::mapDeliveryJobState, farmerOrderId, partnerId)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery job not found"));
    }

    private DeliveryJobState mapDeliveryJobState(ResultSet result, int row) throws SQLException {
        return new DeliveryJobState(
                result.getString("status"),
                result.getObject("order_id", UUID.class),
                result.getString("order_number"),
                result.getObject("consumer_id", UUID.class),
                result.getObject("farmer_user_id", UUID.class),
                result.getString("product_name"),
                result.getObject("scheduled_delivery_date", LocalDate.class));
    }

    private DeliveryJobResponse mapDeliveryJob(ResultSet result, int row) throws SQLException {
        return new DeliveryJobResponse(
                result.getObject("farmer_order_id", UUID.class),
                result.getString("order_number"),
                result.getString("status"),
                result.getObject("scheduled_delivery_date", LocalDate.class),
                result.getString("delivery_time_slot"),
                result.getString("farm_name"),
                result.getString("pickup_address"),
                result.getString("consumer_name"),
                result.getString("consumer_phone"),
                result.getString("delivery_address"),
                result.getString("product_name"),
                result.getInt("quantity"),
                result.getString("unit"),
                result.getBigDecimal("cod_amount"),
                result.getString("partner_name"),
                result.getString("partner_phone"));
    }

    /** The browser shows the same check, but only this one decides whether an order is accepted. */
    private void requireDeliverable(List<LockedProduct> selected, OrderRequest request) {
        DeliveryCoverageService.DeliveryPoint destination =
                coverage.parsePoint(request.deliveryLatitude(), request.deliveryLongitude());
        if (destination == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Choose the delivery point on the map to place this order");
        }
        List<String> undeliverable = selected.stream()
                .filter(product -> coverage.coverage(
                        product.farmLatitude(), product.farmLongitude(), destination).status()
                        != DeliveryCoverageService.DeliveryStatus.DELIVERABLE)
                .map(LockedProduct::name)
                .toList();
        if (!undeliverable.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot be delivered to this address: " + String.join(", ", undeliverable)
                            + ". Remove these items or choose another delivery point.");
        }
    }

    private FarmerProfile requireActiveFarmer(UserAccount user) {
        if (user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer approval is required");
        }
        return farmers.findByUserId(user.getId())
                .filter(profile -> "ACTIVE".equals(profile.getApprovalStatus()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Farmer approval is required"));
    }

    private void requireActiveDeliveryPartner(UserAccount user) {
        if (user.getRole() != UserRole.DELIVERY_PARTNER || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An approved delivery partner account is required");
        }
    }

    private void validateTransition(String currentStatus, FarmerOrderStatus nextStatus) {
        boolean allowed = switch (currentStatus) {
            case "PENDING" -> nextStatus == FarmerOrderStatus.ACCEPTED || nextStatus == FarmerOrderStatus.REJECTED;
            case "ACCEPTED" -> nextStatus == FarmerOrderStatus.PREPARING
                    || nextStatus == FarmerOrderStatus.CANCELLED;
            case "PREPARING" -> nextStatus == FarmerOrderStatus.READY_FOR_PICKUP
                    || nextStatus == FarmerOrderStatus.CANCELLED;
            case "READY_FOR_PICKUP" -> false;
            case "SHIPPED" -> nextStatus == FarmerOrderStatus.OUT_FOR_DELIVERY;
            case "OUT_FOR_DELIVERY" -> nextStatus == FarmerOrderStatus.DELIVERED;
            default -> false;
        };
        if (!allowed) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot change order status from " + currentStatus
                            + " to " + nextStatus.name());
        }
    }

    private String validateRejection(FarmerOrderUpdateRequest request) {
        Set<String> validReasons = Set.of(
                "OUT_OF_STOCK", "PRODUCT_NOT_AVAILABLE", "INSUFFICIENT_QUANTITY", "HARVEST_NOT_READY", "OTHER");
        if (request.rejectionReason() == null || !validReasons.contains(request.rejectionReason())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a valid rejection reason");
        }
        if ("OTHER".equals(request.rejectionReason()) && isBlank(request.rejectionDetails())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a reason for rejecting this order");
        }
        return "OTHER".equals(request.rejectionReason())
                ? "OTHER: " + request.rejectionDetails().trim()
                : request.rejectionReason();
    }

    private String aggregateOrderStatus(UUID orderId) {
        List<String> statuses = jdbc.queryForList("""
                SELECT fo.status
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                WHERE oi.order_id = ?
                """, String.class, orderId);
        if (statuses.isEmpty()) {
            return "PENDING";
        }
        if (statuses.stream().allMatch("REJECTED"::equals)) {
            return "REJECTED";
        }
        if (statuses.stream().allMatch("CANCELLED"::equals)) {
            return "CANCELLED";
        }
        boolean hasActive = statuses.stream()
                .anyMatch(status -> !Set.of("REJECTED", "CANCELLED").contains(status));
        if (!hasActive) {
            return "PARTIALLY_FULFILLED";
        }
        if (statuses.stream().anyMatch(status -> "PENDING".equals(status))) {
            return "PENDING";
        }
        if (statuses.stream().anyMatch(status -> Set.of("REJECTED", "CANCELLED").contains(status))) {
            return "PARTIALLY_FULFILLED";
        }
        return statuses.stream().min((first, second) ->
                Integer.compare(FarmerOrderStatus.valueOf(first).progress(),
                        FarmerOrderStatus.valueOf(second).progress())).orElse("PENDING");
    }

    private String customerStatusMessage(FarmerOrderStatus status, String productName) {
        return switch (status) {
            case ACCEPTED -> "The farmer accepted your " + productName + " order.";
            case REJECTED -> "The farmer could not fulfill your " + productName + " order.";
            case PREPARING -> "Your " + productName + " order is being prepared.";
            case READY_FOR_PICKUP -> "Your " + productName + " order is ready for dispatch.";
            case SHIPPED -> "Your " + productName + " order has shipped.";
            case OUT_FOR_DELIVERY -> "Your " + productName + " order is out for delivery.";
            case DELIVERED -> "Your " + productName + " order has been delivered.";
            case CANCELLED -> "Your " + productName + " order was cancelled by the farmer.";
            default -> "Your " + productName + " order status changed to " + status.displayName() + ".";
        };
    }

    private void createNotification(UUID userId, UUID orderId, UUID farmerOrderId, String title, String message) {
        jdbc.update("""
                INSERT INTO notifications (user_id, order_id, farmer_order_id, title, message)
                VALUES (?, ?, ?, ?, ?)
                """, userId, orderId, farmerOrderId, title, message);
        events.notification(userId, orderId, title, message);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String nullableTrim(String value) {
        return isBlank(value) ? null : value.trim();
    }

    private LockedProduct mapLockedProduct(ResultSet result, int row) throws SQLException {
        return new LockedProduct(
                result.getObject("id", UUID.class),
                result.getObject("farm_id", UUID.class),
                result.getObject("farmer_id", UUID.class),
                result.getString("name"),
                result.getBigDecimal("price"),
                result.getInt("stock_quantity"),
                0,
                result.getObject("farm_latitude") == null ? null : result.getDouble("farm_latitude"),
                result.getObject("farm_longitude") == null ? null : result.getDouble("farm_longitude"));
    }

    public record OrderRequest(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 1000) String deliveryAddress,
            LocalDate scheduledDeliveryDate,
            DeliveryTimeSlot deliveryTimeSlot,
            @jakarta.validation.constraints.NotEmpty @jakarta.validation.constraints.Size(max = 50)
            List<@jakarta.validation.Valid OrderItemRequest> items,
            @jakarta.validation.constraints.DecimalMin("-90") @jakarta.validation.constraints.DecimalMax("90")
            Double deliveryLatitude,
            @jakarta.validation.constraints.DecimalMin("-180") @jakarta.validation.constraints.DecimalMax("180")
            Double deliveryLongitude) {
    }

    public record OrderItemRequest(
            @jakarta.validation.constraints.NotNull UUID productId,
            @jakarta.validation.constraints.Positive @jakarta.validation.constraints.Max(10000) int quantity) {
    }

    public record OrderResponse(
            UUID id,
            String orderNumber,
            BigDecimal totalAmount,
            String status,
            String paymentStatus,
            String paymentMethod,
            Instant orderedAt,
            LocalDate scheduledDeliveryDate,
            String deliveryTimeSlot) {
    }

    public record FarmerOrderResponse(
            UUID farmerOrderId,
            UUID orderId,
            String orderNumber,
            String farmName,
            Instant orderedAt,
            String consumerName,
            String consumerPhone,
            String deliveryAddress,
            String productName,
            String productCategory,
            int quantity,
            String unit,
            BigDecimal price,
            BigDecimal subtotal,
            String status,
            String rejectionReason,
            String trackingNumber,
            String courierPartner,
            LocalDate expectedDeliveryDate,
            String paymentMethod,
            String paymentStatus,
            Instant updatedAt,
            Instant deliveredAt,
            LocalDate scheduledDeliveryDate,
            String deliveryTimeSlot,
            String deliveryPartnerName) {
    }

    public record FarmerOrderUpdateRequest(
            @jakarta.validation.constraints.NotNull FarmerOrderStatus status,
            @jakarta.validation.constraints.Size(max = 40) String rejectionReason,
            @jakarta.validation.constraints.Size(max = 400) String rejectionDetails,
            @jakarta.validation.constraints.Size(max = 120) String trackingNumber,
            @jakarta.validation.constraints.Size(max = 120) String courierPartner,
            LocalDate expectedDeliveryDate) {
    }

    public record FarmerAnalyticsResponse(
            BigDecimal totalRevenue,
            BigDecimal todayRevenue,
            BigDecimal monthlyRevenue,
            BigDecimal yearlyRevenue,
            BigDecimal pendingPayments,
            long pendingOrders,
            long deliveredOrders,
            long lowStockProducts,
            List<SalesPoint> dailySales,
            List<SalesPoint> monthlySales,
            List<TopCrop> topSellingCrops) {
    }

    public record SalesPoint(String label, BigDecimal revenue) {
    }

    public record TopCrop(String name, BigDecimal revenue) {
    }

    public record ConsumerOrderDetails(
            OrderResponse order,
            List<ConsumerOrderItemResponse> items,
            List<TrackingEvent> tracking) {
    }

    public record ConsumerOrderItemResponse(
            UUID farmId,
            String farmName,
            String productName,
            String category,
            String unit,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal totalPrice,
            String status,
            String trackingNumber,
            String courierPartner,
            LocalDate expectedDeliveryDate,
            Instant deliveredAt,
            String deliveryPartnerName,
            String deliveryPartnerPhone,
            Integer reviewRating,
            String reviewText) {
    }

    public record TrackingEvent(String status, String remarks, Instant timestamp) {
    }

    public record DeliveryJobResponse(
            UUID farmerOrderId,
            String orderNumber,
            String status,
            LocalDate scheduledDeliveryDate,
            String deliveryTimeSlot,
            String farmName,
            String pickupAddress,
            String consumerName,
            String consumerPhone,
            String deliveryAddress,
            String productName,
            int quantity,
            String unit,
            BigDecimal codAmount,
            String partnerName,
            String partnerPhone) {
    }

    public record DeliveryJobUpdateRequest(
            @jakarta.validation.constraints.NotNull DeliveryJobStatus status) {
    }

    public enum DeliveryJobStatus {
        PICKED_UP,
        DELIVERED
    }

    public record AdminOrderResponse(
            UUID orderId,
            String orderNumber,
            Instant orderedAt,
            String orderStatus,
            BigDecimal totalAmount,
            String paymentMethod,
            String paymentStatus,
            String consumerName,
            String consumerPhone,
            String deliveryAddress,
            String productName,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal itemTotal,
            String itemStatus,
            String itemPaymentStatus,
            String trackingNumber,
            String courierPartner,
            LocalDate expectedDeliveryDate,
            LocalDate scheduledDeliveryDate,
            String deliveryTimeSlot,
            String deliveryPartnerName) {
    }

    public enum FarmerOrderStatus {
        PENDING(0),
        ACCEPTED(1),
        REJECTED(-1),
        PREPARING(2),
        READY_FOR_PICKUP(3),
        SEARCHING_RIDER(4),
        RIDER_ASSIGNED(5),
        ARRIVED_AT_FARM(6),
        PICKED_UP(7),
        SHIPPED(7),
        OUT_FOR_DELIVERY(8),
        ARRIVED_AT_CUSTOMER(9),
        DELIVERED(10),
        CANCELLED(-1);

        private final int progress;

        FarmerOrderStatus(int progress) {
            this.progress = progress;
        }

        private int progress() {
            return progress;
        }

        private String displayName() {
            return name().replace('_', ' ').toLowerCase();
        }
    }

    public enum DeliveryTimeSlot {
        ASAP("As soon as possible"),
        MORNING("8:00–11:00"),
        MIDDAY("11:00–14:00"),
        AFTERNOON("14:00–17:00"),
        EVENING("17:00–20:00");

        private final String displayName;

        DeliveryTimeSlot(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    record PlacedOrder(UUID id, String orderNumber) {
    }

    private record FarmerOrderState(
            UUID farmerOrderId,
            String status,
            UUID orderItemId,
            UUID orderId,
            UUID productId,
            int quantity,
            BigDecimal subtotal,
            String orderNumber,
            UUID consumerId,
            String productName) {
    }

    private record FarmerOrderPayment(
            String status,
            String paymentStatus,
            UUID orderId,
            String paymentMethod,
            UUID consumerId,
            String orderNumber) {
    }

    private record DeliveryJobState(
            String status,
            UUID orderId,
            String orderNumber,
            UUID consumerId,
            UUID farmerUserId,
            String productName,
            LocalDate scheduledDeliveryDate) {
    }

    record LockedProduct(
            UUID id,
            UUID farmId,
            UUID farmerId,
            String name,
            BigDecimal price,
            int stockQuantity,
            int quantity,
            Double farmLatitude,
            Double farmLongitude) {
    }
}
