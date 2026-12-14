package com.farmconnect.delivery;

import com.farmconnect.realtime.RealtimeEventPublisher;
import com.farmconnect.user.AccountStatus;
import com.farmconnect.user.UserAccount;
import com.farmconnect.user.UserRole;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class DeliveryDispatchService {
    private static final double INITIAL_RADIUS_KM = 5.0;
    private static final double MAX_RADIUS_KM = 10.0;
    private static final int OFFER_SECONDS = 30;
    private static final int MAX_OTP_ATTEMPTS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final RealtimeEventPublisher events;
    private final OtpAttemptRecorder otpAttempts;

    public DeliveryDispatchService(
            JdbcTemplate jdbc, RealtimeEventPublisher events, OtpAttemptRecorder otpAttempts) {
        this.jdbc = jdbc;
        this.events = events;
        this.otpAttempts = otpAttempts;
    }

    @Transactional(readOnly = true)
    public PartnerProfile profile(UserAccount user) {
        requirePartner(user);
        return jdbc.query("""
                SELECT online_status, vehicle_type, vehicle_registration
                FROM delivery_partner_profiles WHERE user_id = ?
                """, (result, row) -> new PartnerProfile(
                result.getString("online_status"),
                result.getString("vehicle_type"),
                result.getString("vehicle_registration")), user.getId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery profile not found"));
    }

    @Transactional
    public PartnerProfile updateProfile(UserAccount user, VehicleUpdate update) {
        requirePartner(user);
        jdbc.update("""
                UPDATE delivery_partner_profiles
                SET vehicle_type = ?, vehicle_registration = ?, updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                """, update.vehicleType().trim(), update.vehicleRegistration().trim(), user.getId());
        return profile(user);
    }

    @Transactional
    public PartnerProfile setAvailability(UserAccount user, AvailabilityUpdate update) {
        requirePartner(user);
        if (update.online()) {
            PartnerProfile profile = profile(user);
            if (isBlank(profile.vehicleType()) || isBlank(profile.vehicleRegistration())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT, "Add your vehicle type and registration before going online");
            }
        }
        String status = update.online() ? "ONLINE" : "OFFLINE";
        jdbc.update("""
                UPDATE delivery_partner_profiles
                SET online_status = ?, updated_at = CURRENT_TIMESTAMP
                WHERE user_id = ?
                """, status, user.getId());
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "PARTNER_AVAILABILITY");
        message.put("partnerId", user.getId().toString());
        message.put("name", user.getName());
        message.put("status", status);
        events.partnerAvailability(user.getId(), message);
        return profile(user);
    }

    @Transactional(readOnly = true)
    public List<OfferResponse> offers(UserAccount user) {
        requirePartner(user);
        return jdbc.query("""
                SELECT d.id AS offer_id, d.farmer_order_id, d.expires_at, o.order_number,
                       f.farm_name, f.location AS pickup_address, p.name AS product_name,
                       oi.quantity, p.unit, oi.subtotal AS cod_amount, dj.delivery_earning,
                       loc.latitude AS rider_latitude, loc.longitude AS rider_longitude,
                       f.latitude AS farm_latitude, f.longitude AS farm_longitude
                FROM dispatch_offers d
                JOIN delivery_jobs dj ON dj.farmer_order_id = d.farmer_order_id
                JOIN farmer_orders fo ON fo.id = d.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                LEFT JOIN rider_locations loc ON loc.partner_id = d.partner_id
                WHERE d.partner_id = ? AND d.status = 'OPEN'
                  AND d.expires_at > CURRENT_TIMESTAMP
                ORDER BY d.offered_at
                """, (result, row) -> {
            double distance = result.getObject("rider_latitude") == null
                    ? 0
                    : distanceKm(
                            result.getDouble("rider_latitude"), result.getDouble("rider_longitude"),
                            result.getDouble("farm_latitude"), result.getDouble("farm_longitude"));
            return new OfferResponse(
                    result.getObject("offer_id", UUID.class),
                    result.getObject("farmer_order_id", UUID.class),
                    result.getString("order_number"),
                    result.getString("farm_name"),
                    result.getString("pickup_address"),
                    result.getString("product_name"),
                    result.getInt("quantity"),
                    result.getString("unit"),
                    result.getBigDecimal("cod_amount"),
                    result.getBigDecimal("delivery_earning"),
                    distance,
                    result.getTimestamp("expires_at").toInstant());
        }, user.getId());
    }

    @Transactional
    public void beginSearch(UUID farmerOrderId, UUID farmerUserId) {
        List<SearchOrder> matches = jdbc.query("""
                SELECT fo.status, fo.farmer_id, oi.order_id, o.order_number, o.user_id AS consumer_id,
                       o.delivery_address, o.delivery_latitude, o.delivery_longitude,
                       o.scheduled_delivery_date, o.delivery_time_slot,
                       farmer.user_id AS farmer_user_id, f.farm_name, f.location AS pickup_address,
                       f.latitude AS farm_latitude, f.longitude AS farm_longitude,
                       p.name AS product_name, oi.quantity, p.unit, oi.subtotal AS cod_amount
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                JOIN farmers farmer ON farmer.id = fo.farmer_id
                WHERE fo.id = ? AND farmer.user_id = ?
                FOR UPDATE OF fo
                """, this::mapSearchOrder, farmerOrderId, farmerUserId);
        SearchOrder order = matches.stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        if (!"READY_FOR_PICKUP".equals(order.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order is not ready for pickup");
        }
        if (order.farmLatitude() == null || order.farmLongitude() == null
                || order.deliveryLatitude() == null || order.deliveryLongitude() == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Farm and delivery map coordinates are required to dispatch a rider");
        }
        if (!isDispatchWindowOpen(order.scheduledDeliveryDate(), order.deliveryTimeSlot())) {
            return;
        }
        jdbc.update("""
                INSERT INTO delivery_jobs (farmer_order_id, partner_id, status)
                VALUES (?, NULL, 'SEARCHING_RIDER')
                """, farmerOrderId);
        jdbc.update("""
                UPDATE farmer_orders SET status = 'SEARCHING_RIDER', updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, farmerOrderId);
        String message = "We’re finding a delivery partner for order " + order.orderNumber() + ".";
        track(order.orderId(), "READY_FOR_PICKUP", "SEARCHING_RIDER", farmerUserId, message);
        notifyUser(order.consumerId(), order.orderId(), farmerOrderId, "Finding a delivery partner", message);
        events.order(order.orderId(), event(
                "ORDER_STATUS", order.orderId(), farmerOrderId, "SEARCHING_RIDER", message));
        dispatchNext(farmerOrderId);
    }

    @Transactional
    public void acceptOffer(UserAccount user, UUID offerId) {
        requirePartner(user);
        List<OfferAssignment> matches = jdbc.query("""
                SELECT d.farmer_order_id, d.status AS offer_status, d.expires_at,
                       dj.status AS job_status, o.id AS order_id, o.order_number,
                       o.user_id AS consumer_id, o.payment_method,
                       fo.farmer_id, farmer.user_id AS farmer_user_id,
                       f.farm_name, p.name AS product_name
                FROM dispatch_offers d
                JOIN delivery_jobs dj ON dj.farmer_order_id = d.farmer_order_id
                JOIN farmer_orders fo ON fo.id = d.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                JOIN farmers farmer ON farmer.id = fo.farmer_id
                WHERE d.id = ? AND d.partner_id = ?
                FOR UPDATE OF d, dj, fo
                """, this::mapAssignment, offerId, user.getId());
        OfferAssignment assignment = matches.stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dispatch offer not found"));
        if (!"OPEN".equals(assignment.offerStatus())
                || assignment.expiresAt().isBefore(Instant.now())
                || !"SEARCHING_RIDER".equals(assignment.jobStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This dispatch offer has expired");
        }
        int accepted = jdbc.update("""
                UPDATE dispatch_offers SET status = 'ACCEPTED', responded_at = CURRENT_TIMESTAMP
                WHERE id = ? AND partner_id = ? AND status = 'OPEN' AND expires_at > CURRENT_TIMESTAMP
                """, offerId, user.getId());
        int assigned = jdbc.update("""
                UPDATE delivery_jobs
                SET partner_id = ?, status = 'RIDER_ASSIGNED', assigned_at = CURRENT_TIMESTAMP
                WHERE farmer_order_id = ? AND partner_id IS NULL AND status = 'SEARCHING_RIDER'
                """, user.getId(), assignment.farmerOrderId());
        if (accepted != 1 || assigned != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Another partner accepted this order");
        }
        jdbc.update("""
                UPDATE dispatch_offers SET status = 'EXPIRED', responded_at = CURRENT_TIMESTAMP
                WHERE farmer_order_id = ? AND id <> ? AND status = 'OPEN'
                """, assignment.farmerOrderId(), offerId);
        jdbc.update("""
                UPDATE farmer_orders SET status = 'RIDER_ASSIGNED', updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """, assignment.farmerOrderId());

        String pickupOtp = newOtp();
        String deliveryOtp = newOtp();
        jdbc.update("""
                UPDATE delivery_jobs
                SET pickup_otp_hash = ?, pickup_otp_expires_at = CURRENT_TIMESTAMP + INTERVAL '24 hours',
                    delivery_otp_hash = ?, delivery_otp_expires_at = CURRENT_TIMESTAMP + INTERVAL '24 hours'
                WHERE farmer_order_id = ?
                """, hashOtp(pickupOtp), hashOtp(deliveryOtp), assignment.farmerOrderId());

        String assignedMessage = user.getName() + " accepted your delivery and is on the way to "
                + assignment.farmName() + ".";
        notifyUser(assignment.consumerId(), assignment.orderId(), assignment.farmerOrderId(),
                "Delivery partner assigned", assignedMessage + " Delivery code: " + deliveryOtp);
        notifyUser(assignment.farmerUserId(), assignment.orderId(), assignment.farmerOrderId(),
                "Delivery partner assigned",
                user.getName() + " accepted the pickup. Pickup code: " + pickupOtp);
        track(assignment.orderId(), "SEARCHING_RIDER", "RIDER_ASSIGNED", user.getId(), assignedMessage);
        Map<String, Object> update = event(
                "RIDER_ASSIGNED", assignment.orderId(), assignment.farmerOrderId(),
                "RIDER_ASSIGNED", assignedMessage);
        update.put("riderName", user.getName());
        update.put("riderPhone", user.getPhone());
        update.put("vehicleType", profile(user).vehicleType());
        update.put("vehicleRegistration", profile(user).vehicleRegistration());
        events.order(assignment.orderId(), update);
        Map<String, Object> availability = event("PARTNER_AVAILABILITY", null, null, null, null);
        availability.put("partnerId", user.getId().toString());
        availability.put("status", "ON_TRIP");
        events.partnerAvailability(user.getId(), availability);
    }

    @Transactional
    public void rejectOffer(UserAccount user, UUID offerId) {
        requirePartner(user);
        List<UUID> jobs = jdbc.query("""
                UPDATE dispatch_offers
                SET status = 'REJECTED', responded_at = CURRENT_TIMESTAMP
                WHERE id = ? AND partner_id = ? AND status = 'OPEN' AND expires_at > CURRENT_TIMESTAMP
                RETURNING farmer_order_id
                """, (result, row) -> result.getObject("farmer_order_id", UUID.class), offerId, user.getId());
        if (jobs.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This dispatch offer is no longer available");
        }
        dispatchNext(jobs.get(0));
    }

    @Transactional
    public void advanceStatus(UserAccount user, UUID farmerOrderId, StatusUpdate update) {
        requirePartner(user);
        JobTransition job = jdbc.query("""
                SELECT dj.status, dj.pickup_otp_hash, dj.pickup_otp_expires_at,
                       dj.pickup_otp_attempts, dj.delivery_otp_hash, dj.delivery_otp_expires_at,
                       dj.delivery_otp_attempts, o.id AS order_id, o.order_number,
                       o.payment_method, o.user_id AS consumer_id, farmer.user_id AS farmer_user_id,
                       p.name AS product_name
                FROM delivery_jobs dj
                JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farmers farmer ON farmer.id = fo.farmer_id
                WHERE dj.farmer_order_id = ? AND dj.partner_id = ?
                FOR UPDATE OF dj, fo
                """, this::mapJobTransition, farmerOrderId, user.getId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Active delivery not found"));

        String previous = job.status();
        String next = update.status();
        if (!isAllowedTransition(previous, next)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Cannot change delivery from " + previous + " to " + next);
        }
        if ("ARRIVED_AT_FARM".equals(next) && job.pickupOtpHash() == null) {
            ensureMissingOtps(job, farmerOrderId, true);
        } else if ("ARRIVED_AT_CUSTOMER".equals(next) && job.deliveryOtpHash() == null) {
            ensureMissingOtps(job, farmerOrderId, false);
        }
        if ("PICKED_UP".equals(next)) {
            verifyOtp(update.otp(), job.pickupOtpHash(), job.pickupOtpExpiresAt(),
                    job.pickupOtpAttempts(), farmerOrderId, true);
        }
        if ("DELIVERED".equals(next)) {
            verifyOtp(update.otp(), job.deliveryOtpHash(), job.deliveryOtpExpiresAt(),
                    job.deliveryOtpAttempts(), farmerOrderId, false);
            if ("COD".equals(job.paymentMethod()) && !Boolean.TRUE.equals(update.codCollected())) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Confirm cash collection before completing this COD delivery");
            }
        }

        String message = transitionMessage(next, job.productName());
        jdbc.update("""
                UPDATE delivery_jobs
                SET status = ?,
                    arrived_at_farm = CASE WHEN ? = 'ARRIVED_AT_FARM' THEN CURRENT_TIMESTAMP ELSE arrived_at_farm END,
                    picked_up_at = CASE WHEN ? = 'PICKED_UP' THEN CURRENT_TIMESTAMP ELSE picked_up_at END,
                    arrived_at_customer = CASE WHEN ? = 'ARRIVED_AT_CUSTOMER' THEN CURRENT_TIMESTAMP ELSE arrived_at_customer END,
                    delivered_at = CASE WHEN ? = 'DELIVERED' THEN CURRENT_TIMESTAMP ELSE delivered_at END,
                    pickup_otp_verified_at = CASE WHEN ? = 'PICKED_UP' THEN CURRENT_TIMESTAMP ELSE pickup_otp_verified_at END,
                    delivery_otp_verified_at = CASE WHEN ? = 'DELIVERED' THEN CURRENT_TIMESTAMP ELSE delivery_otp_verified_at END,
                    cod_collection_confirmed = CASE WHEN ? = 'DELIVERED' THEN ? ELSE cod_collection_confirmed END
                WHERE farmer_order_id = ? AND partner_id = ?
                """, next, next, next, next, next, next, next,
                next, Boolean.TRUE.equals(update.codCollected()), farmerOrderId, user.getId());

        String farmerOrderStatus = "PICKED_UP".equals(next) ? "OUT_FOR_DELIVERY" : next;
        jdbc.update("""
                UPDATE farmer_orders
                SET status = ?, updated_at = CURRENT_TIMESTAMP,
                    tracking_number = COALESCE(tracking_number, ?),
                    courier_partner = 'FarmConnect',
                    delivered_at = CASE WHEN ? = 'DELIVERED' THEN CURRENT_TIMESTAMP ELSE delivered_at END
                WHERE id = ?
                """, farmerOrderStatus,
                "FC-" + job.orderNumber() + "-" + farmerOrderId.toString().substring(0, 8).toUpperCase(),
                next, farmerOrderId);
        track(job.orderId(), previous, next, user.getId(), message);
        notifyUser(job.consumerId(), job.orderId(), farmerOrderId, "Delivery update", message);
        notifyUser(job.farmerUserId(), job.orderId(), farmerOrderId, "Delivery update", message);
        events.order(job.orderId(), event("ORDER_STATUS", job.orderId(), farmerOrderId, next, message));
        if ("DELIVERED".equals(next)) {
            String aggregateStatus = aggregateOrderStatus(job.orderId());
            jdbc.update("""
                    UPDATE orders SET status = ?, updated_at = CURRENT_TIMESTAMP,
                        delivered_at = CASE WHEN ? = 'DELIVERED' THEN CURRENT_TIMESTAMP ELSE delivered_at END
                    WHERE id = ?
                    """, aggregateStatus, aggregateStatus, job.orderId());
        }
    }

    @Transactional
    public void updateLocation(UUID partnerId, LocationUpdate location) {
        int allowed = jdbc.queryForObject("""
                SELECT COUNT(*) FROM users u
                JOIN delivery_partner_profiles profile ON profile.user_id = u.id
                WHERE u.id = ? AND u.role = 'DELIVERY_PARTNER' AND u.status = 'ACTIVE'
                  AND (profile.online_status = 'ONLINE' OR EXISTS (
                      SELECT 1 FROM delivery_jobs dj
                      WHERE dj.partner_id = u.id AND dj.status IN (
                          'RIDER_ASSIGNED', 'ARRIVED_AT_FARM', 'PICKED_UP',
                          'OUT_FOR_DELIVERY', 'ARRIVED_AT_CUSTOMER'
                      )
                  ))
                """, Integer.class, partnerId);
        if (allowed == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Partner must be online or on an active delivery");
        }
        jdbc.update("""
                INSERT INTO rider_locations (partner_id, latitude, longitude, heading, speed_mps, updated_at)
                VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
                ON CONFLICT (partner_id) DO UPDATE SET
                    latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude,
                    heading = EXCLUDED.heading, speed_mps = EXCLUDED.speed_mps,
                    updated_at = CURRENT_TIMESTAMP
                """, partnerId, location.latitude(), location.longitude(), location.heading(), location.speedMps());

        List<LocationTarget> targets = jdbc.query("""
                SELECT o.id AS order_id, fo.id AS farmer_order_id,
                       CASE WHEN dj.status IN ('RIDER_ASSIGNED', 'ARRIVED_AT_FARM')
                            THEN f.latitude ELSE o.delivery_latitude END AS target_latitude,
                       CASE WHEN dj.status IN ('RIDER_ASSIGNED', 'ARRIVED_AT_FARM')
                            THEN f.longitude ELSE o.delivery_longitude END AS target_longitude
                FROM delivery_jobs dj
                JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                WHERE dj.partner_id = ? AND dj.status IN (
                    'RIDER_ASSIGNED', 'ARRIVED_AT_FARM', 'PICKED_UP',
                    'OUT_FOR_DELIVERY', 'ARRIVED_AT_CUSTOMER'
                )
                """, (result, row) -> new LocationTarget(
                result.getObject("order_id", UUID.class),
                result.getObject("farmer_order_id", UUID.class),
                result.getObject("target_latitude") == null ? null : result.getDouble("target_latitude"),
                result.getObject("target_longitude") == null ? null : result.getDouble("target_longitude")),
                partnerId);
        for (LocationTarget target : targets) {
            Integer eta = target.latitude() == null ? null
                    : Math.max(1, (int) Math.ceil(distanceKm(
                            location.latitude(), location.longitude(), target.latitude(), target.longitude()) / 0.35));
            if (eta != null) {
                jdbc.update("UPDATE delivery_jobs SET eta_minutes = ? WHERE farmer_order_id = ?",
                        eta, target.farmerOrderId());
            }
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("type", "RIDER_LOCATION");
            message.put("orderId", target.orderId().toString());
            message.put("farmerOrderId", target.farmerOrderId().toString());
            message.put("latitude", location.latitude());
            message.put("longitude", location.longitude());
            message.put("heading", location.heading());
            message.put("speedMps", location.speedMps());
            message.put("etaMinutes", eta);
            message.put("timestamp", Instant.now().toString());
            events.location(target.orderId(), message);
        }
        Map<String, Object> adminLocation = new LinkedHashMap<>();
        adminLocation.put("type", "PARTNER_LOCATION");
        adminLocation.put("partnerId", partnerId.toString());
        adminLocation.put("latitude", location.latitude());
        adminLocation.put("longitude", location.longitude());
        adminLocation.put("heading", location.heading());
        adminLocation.put("speedMps", location.speedMps());
        adminLocation.put("timestamp", Instant.now().toString());
        events.adminEvent(adminLocation);
    }

    @Transactional(readOnly = true)
    public EarningsSummary earnings(UserAccount user) {
        requirePartner(user);
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN dj.status = 'DELIVERED'
                                         AND dj.delivered_at::date = CURRENT_DATE
                                         THEN dj.delivery_earning ELSE 0 END), 0) AS earnings_today,
                       COALESCE(SUM(CASE WHEN dj.status = 'DELIVERED'
                                         AND dj.delivered_at::date = CURRENT_DATE
                                         AND dj.cod_collection_confirmed
                                         THEN oi.subtotal ELSE 0 END), 0) AS cod_today,
                       COALESCE(SUM(CASE WHEN dj.status = 'DELIVERED'
                                         THEN dj.delivery_earning ELSE 0 END), 0) AS total_earnings,
                       COUNT(*) FILTER (WHERE dj.status = 'DELIVERED') AS completed_deliveries
                FROM delivery_jobs dj
                JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                WHERE dj.partner_id = ?
                """, (result, row) -> new EarningsSummary(
                result.getBigDecimal("earnings_today"),
                result.getBigDecimal("cod_today"),
                result.getBigDecimal("total_earnings"),
                result.getLong("completed_deliveries")), user.getId());
    }

    @Transactional(readOnly = true)
    public TrackingResponse consumerTracking(UserAccount user, UUID orderId) {
        if (user.getRole() != UserRole.CONSUMER || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An active consumer account is required");
        }
        List<TrackingItem> items = jdbc.query("""
                SELECT fo.id AS farmer_order_id, fo.status AS item_status, o.id AS order_id,
                       o.order_number, o.status AS order_status, o.delivery_address,
                       o.delivery_latitude, o.delivery_longitude,
                       o.scheduled_delivery_date, o.delivery_time_slot,
                       p.name AS product_name, oi.quantity, p.unit,
                       f.farm_name, f.location AS farm_address, f.latitude AS farm_latitude,
                       f.longitude AS farm_longitude, farmer.name AS farmer_name, farmer.phone AS farmer_phone,
                       dj.status AS delivery_status, dj.eta_minutes,
                       partner.name AS rider_name, partner.phone AS rider_phone,
                       profile.vehicle_type, loc.latitude AS rider_latitude, loc.longitude AS rider_longitude
                FROM orders o
                JOIN order_items oi ON oi.order_id = o.id
                JOIN farmer_orders fo ON fo.order_item_id = oi.id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                JOIN farmers farmer_profile ON farmer_profile.id = fo.farmer_id
                JOIN users farmer ON farmer.id = farmer_profile.user_id
                LEFT JOIN delivery_jobs dj ON dj.farmer_order_id = fo.id
                LEFT JOIN users partner ON partner.id = dj.partner_id
                LEFT JOIN delivery_partner_profiles profile ON profile.user_id = partner.id
                LEFT JOIN rider_locations loc
                    ON loc.partner_id = partner.id AND loc.updated_at >= dj.assigned_at
                WHERE o.id = ? AND o.user_id = ?
                ORDER BY p.name
                """, (result, row) -> {
            String deliveryStatus = result.getString("delivery_status");
            boolean live = deliveryStatus != null && List.of(
                    "RIDER_ASSIGNED", "ARRIVED_AT_FARM", "PICKED_UP",
                    "OUT_FOR_DELIVERY", "ARRIVED_AT_CUSTOMER").contains(deliveryStatus);
            return new TrackingItem(
                    result.getObject("farmer_order_id", UUID.class),
                    result.getString("item_status"),
                    result.getString("delivery_status"),
                    result.getString("product_name"),
                    result.getInt("quantity"),
                    result.getString("unit"),
                    result.getString("farm_name"),
                    result.getString("farm_address"),
                    nullableDouble(result, "farm_latitude"),
                    nullableDouble(result, "farm_longitude"),
                    result.getString("farmer_name"),
                    result.getString("farmer_phone"),
                    live ? result.getString("rider_name") : null,
                    live ? result.getString("rider_phone") : null,
                    live ? result.getString("vehicle_type") : null,
                    live ? nullableDouble(result, "rider_latitude") : null,
                    live ? nullableDouble(result, "rider_longitude") : null,
                    live ? (Integer) result.getObject("eta_minutes") : null,
                    result.getObject("delivery_latitude") == null
                            ? null : result.getDouble("delivery_latitude"),
                    result.getObject("delivery_longitude") == null
                            ? null : result.getDouble("delivery_longitude"),
                    result.getObject("scheduled_delivery_date", LocalDate.class),
                    result.getString("delivery_time_slot"),
                    result.getString("order_number"),
                    result.getString("order_status"),
                    result.getString("delivery_address"));
        }, orderId, user.getId());
        if (items.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        }
        TrackingItem first = items.get(0);
        return new TrackingResponse(
                orderId,
                first.orderNumber(),
                first.orderStatus(),
                first.deliveryAddress(),
                first.deliveryLatitude(),
                first.deliveryLongitude(),
                items);
    }

    @Transactional(readOnly = true)
    public ControlTowerSnapshot controlTower(UserAccount user) {
        requireAdmin(user);
        List<OnlinePartner> partners = jdbc.query("""
                SELECT profile.user_id, u.name, u.phone, profile.online_status,
                       profile.vehicle_type, profile.vehicle_registration,
                       loc.latitude, loc.longitude, loc.updated_at,
                       CASE WHEN EXISTS (
                           SELECT 1 FROM delivery_jobs active
                           WHERE active.partner_id = profile.user_id AND active.status <> 'DELIVERED'
                       ) THEN 'ON_TRIP' ELSE 'IDLE' END AS trip_status
                FROM delivery_partner_profiles profile
                JOIN users u ON u.id = profile.user_id
                LEFT JOIN rider_locations loc ON loc.partner_id = profile.user_id
                WHERE profile.online_status = 'ONLINE' OR EXISTS (
                    SELECT 1 FROM delivery_jobs active
                    WHERE active.partner_id = profile.user_id AND active.status <> 'DELIVERED'
                )
                ORDER BY profile.online_status DESC, u.name
                """, (result, row) -> new OnlinePartner(
                result.getObject("user_id", UUID.class),
                result.getString("name"),
                result.getString("phone"),
                result.getString("online_status"),
                result.getString("vehicle_type"),
                result.getString("vehicle_registration"),
                nullableDouble(result, "latitude"),
                nullableDouble(result, "longitude"),
                nullableInstant(result, "updated_at"),
                result.getString("trip_status")));
        List<ActiveDispatch> activeOrders = jdbc.query("""
                SELECT dj.farmer_order_id, o.id AS order_id, o.order_number, dj.status,
                       f.farm_name, f.latitude AS farm_latitude, f.longitude AS farm_longitude,
                       o.delivery_address, o.delivery_latitude, o.delivery_longitude,
                       dj.eta_minutes, dj.assigned_at, partner.id AS partner_id,
                       partner.name AS partner_name, partner.phone AS partner_phone
                FROM delivery_jobs dj
                JOIN farmer_orders fo ON fo.id = dj.farmer_order_id
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                LEFT JOIN users partner ON partner.id = dj.partner_id
                WHERE dj.status <> 'DELIVERED'
                ORDER BY dj.assigned_at
                """, (result, row) -> new ActiveDispatch(
                result.getObject("farmer_order_id", UUID.class),
                result.getObject("order_id", UUID.class),
                result.getString("order_number"),
                result.getString("status"),
                result.getString("farm_name"),
                nullableDouble(result, "farm_latitude"),
                nullableDouble(result, "farm_longitude"),
                result.getString("delivery_address"),
                nullableDouble(result, "delivery_latitude"),
                nullableDouble(result, "delivery_longitude"),
                result.getObject("eta_minutes", Integer.class),
                result.getTimestamp("assigned_at").toInstant(),
                result.getObject("partner_id", UUID.class),
                result.getString("partner_name"),
                result.getString("partner_phone")));
        return new ControlTowerSnapshot(partners, activeOrders);
    }

    @Transactional
    @Scheduled(fixedDelay = 5000)
    public void expireOffersAndDispatch() {
        List<ReadyForDispatch> readyOrders = jdbc.query("""
                SELECT fo.id AS farmer_order_id, farmer.user_id AS farmer_user_id
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                JOIN farmers farmer ON farmer.id = fo.farmer_id
                WHERE fo.status = 'READY_FOR_PICKUP'
                  AND f.latitude IS NOT NULL AND f.longitude IS NOT NULL
                  AND o.delivery_latitude IS NOT NULL AND o.delivery_longitude IS NOT NULL
                  AND NOT EXISTS (
                      SELECT 1 FROM delivery_jobs dj WHERE dj.farmer_order_id = fo.id
                  )
                """, (result, row) -> new ReadyForDispatch(
                result.getObject("farmer_order_id", UUID.class),
                result.getObject("farmer_user_id", UUID.class)));
        for (ReadyForDispatch ready : readyOrders) {
            beginSearch(ready.farmerOrderId(), ready.farmerUserId());
        }

        List<UUID> expired = jdbc.query("""
                UPDATE dispatch_offers SET status = 'EXPIRED', responded_at = CURRENT_TIMESTAMP
                WHERE status = 'OPEN' AND expires_at <= CURRENT_TIMESTAMP
                RETURNING farmer_order_id
                """, (result, row) -> result.getObject("farmer_order_id", UUID.class));
        for (UUID farmerOrderId : expired) {
            dispatchNext(farmerOrderId);
        }
        List<UUID> searching = jdbc.query("""
                SELECT farmer_order_id FROM delivery_jobs
                WHERE status = 'SEARCHING_RIDER' AND NOT EXISTS (
                    SELECT 1 FROM dispatch_offers d
                    WHERE d.farmer_order_id = delivery_jobs.farmer_order_id AND d.status = 'OPEN'
                )
                """, (result, row) -> result.getObject("farmer_order_id", UUID.class));
        for (UUID farmerOrderId : searching) {
            dispatchNext(farmerOrderId);
        }
    }

    private void dispatchNext(UUID farmerOrderId) {
        List<SearchOrder> matches = jdbc.query("""
                SELECT fo.status, fo.farmer_id, oi.order_id, o.order_number, o.user_id AS consumer_id,
                       o.delivery_address, o.delivery_latitude, o.delivery_longitude,
                       o.scheduled_delivery_date, o.delivery_time_slot,
                       farmer.user_id AS farmer_user_id, f.farm_name, f.location AS pickup_address,
                       f.latitude AS farm_latitude, f.longitude AS farm_longitude,
                       p.name AS product_name, oi.quantity, p.unit, oi.subtotal AS cod_amount
                FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id
                JOIN orders o ON o.id = oi.order_id
                JOIN products p ON p.id = oi.product_id
                JOIN farms f ON f.id = p.farm_id
                JOIN farmers farmer ON farmer.id = fo.farmer_id
                JOIN delivery_jobs dj ON dj.farmer_order_id = fo.id
                WHERE fo.id = ? AND dj.status = 'SEARCHING_RIDER'
                """, this::mapSearchOrder, farmerOrderId);
        if (matches.isEmpty()) {
            return;
        }
        SearchOrder order = matches.get(0);
        List<NearbyPartner> partners = jdbc.query("""
                SELECT profile.user_id, u.name, loc.latitude, loc.longitude
                FROM delivery_partner_profiles profile
                JOIN users u ON u.id = profile.user_id
                JOIN rider_locations loc ON loc.partner_id = profile.user_id
                WHERE profile.online_status = 'ONLINE' AND u.status = 'ACTIVE'
                  AND loc.updated_at > CURRENT_TIMESTAMP - INTERVAL '2 minutes'
                  AND NOT EXISTS (
                      SELECT 1 FROM dispatch_offers d
                      WHERE d.farmer_order_id = ? AND d.partner_id = profile.user_id
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM delivery_jobs active
                      WHERE active.partner_id = profile.user_id AND active.status <> 'DELIVERED'
                  )
                """, (result, row) -> new NearbyPartner(
                result.getObject("user_id", UUID.class),
                result.getString("name"),
                result.getDouble("latitude"),
                result.getDouble("longitude")), farmerOrderId);
        if (partners.isEmpty()) {
            return;
        }
        List<NearbyPartner> withinFive = partners.stream()
                .filter(partner -> distanceKm(
                        partner.latitude(), partner.longitude(), order.farmLatitude(), order.farmLongitude())
                        <= INITIAL_RADIUS_KM)
                .toList();
        List<NearbyPartner> eligible = withinFive.isEmpty()
                ? partners.stream().filter(partner -> distanceKm(
                        partner.latitude(), partner.longitude(), order.farmLatitude(), order.farmLongitude())
                        <= MAX_RADIUS_KM).toList()
                : withinFive;
        eligible.stream()
                .min((first, second) -> Double.compare(
                        distanceKm(first.latitude(), first.longitude(), order.farmLatitude(), order.farmLongitude()),
                        distanceKm(second.latitude(), second.longitude(), order.farmLatitude(), order.farmLongitude())))
                .ifPresent(partner -> createOffer(farmerOrderId, order, partner));
    }

    private void createOffer(UUID farmerOrderId, SearchOrder order, NearbyPartner partner) {
        List<UUID> offerIds = jdbc.query("""
                INSERT INTO dispatch_offers (farmer_order_id, partner_id, expires_at)
                SELECT ?, ?, CURRENT_TIMESTAMP + (? * INTERVAL '1 second')
                WHERE NOT EXISTS (
                    SELECT 1 FROM dispatch_offers WHERE farmer_order_id = ? AND status = 'OPEN'
                )
                RETURNING id
                """, (result, row) -> result.getObject("id", UUID.class),
                farmerOrderId, partner.id(), OFFER_SECONDS, farmerOrderId);
        if (offerIds.isEmpty()) {
            return;
        }

        double distance = distanceKm(
                partner.latitude(), partner.longitude(), order.farmLatitude(), order.farmLongitude());
        Map<String, Object> offer = new LinkedHashMap<>();
        offer.put("type", "DELIVERY_OFFER");
        offer.put("offerId", offerIds.get(0).toString());
        offer.put("farmerOrderId", farmerOrderId.toString());
        offer.put("orderNumber", order.orderNumber());
        offer.put("farmName", order.farmName());
        offer.put("pickupAddress", order.pickupAddress());
        offer.put("productName", order.productName());
        offer.put("quantity", order.quantity());
        offer.put("unit", order.unit());
        offer.put("distanceKm", BigDecimal.valueOf(distance).setScale(1, java.math.RoundingMode.HALF_UP));
        offer.put("estimatedEarning", BigDecimal.valueOf(65));
        offer.put("expiresAt", Instant.now().plusSeconds(OFFER_SECONDS).toString());
        events.deliveryOffer(partner.id(), offer);
        notifyUser(partner.id(), order.orderId(), farmerOrderId,
                "Nearby pickup request",
                String.format("%.1f km from you · Est. earning ₹65. Accept within %d seconds.",
                        distance, OFFER_SECONDS));
    }

    private boolean isDispatchWindowOpen(LocalDate deliveryDate, String timeSlot) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE
                    WHEN ? = 'ASAP' OR ? < CURRENT_DATE THEN TRUE
                    WHEN ? > CURRENT_DATE THEN FALSE
                    ELSE CASE ?
                        WHEN 'MORNING' THEN TIME '08:00'
                        WHEN 'MIDDAY' THEN TIME '11:00'
                        WHEN 'AFTERNOON' THEN TIME '14:00'
                        WHEN 'EVENING' THEN TIME '17:00'
                        ELSE CURRENT_TIME
                    END <= LOCALTIME + INTERVAL '30 minutes'
                END
                """, Boolean.class, timeSlot, deliveryDate, deliveryDate, timeSlot));
    }

    private void verifyOtp(
            String supplied,
            String expectedHash,
            Instant expiresAt,
            int attempts,
            UUID farmerOrderId,
            boolean pickup) {
        if (attempts >= MAX_OTP_ATTEMPTS) {
            throw new ResponseStatusException(HttpStatus.LOCKED, "Too many OTP attempts; contact support");
        }
        if (isBlank(supplied) || expectedHash == null || expiresAt == null || expiresAt.isBefore(Instant.now())) {
            otpAttempts.recordAfterRollback(farmerOrderId, pickup);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The verification code is missing or expired");
        }
        boolean matches = MessageDigest.isEqual(
                expectedHash.getBytes(StandardCharsets.US_ASCII),
                hashOtp(supplied.trim()).getBytes(StandardCharsets.US_ASCII));
        if (!matches) {
            otpAttempts.recordAfterRollback(farmerOrderId, pickup);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The verification code is incorrect");
        }
    }

    private void ensureMissingOtps(JobTransition job, UUID farmerOrderId, boolean includePickup) {
        String pickupOtp = includePickup && job.pickupOtpHash() == null ? newOtp() : null;
        String deliveryOtp = job.deliveryOtpHash() == null ? newOtp() : null;
        jdbc.update("""
                UPDATE delivery_jobs
                SET pickup_otp_hash = COALESCE(pickup_otp_hash, ?),
                    pickup_otp_expires_at = CASE WHEN pickup_otp_hash IS NULL
                        THEN CURRENT_TIMESTAMP + INTERVAL '24 hours' ELSE pickup_otp_expires_at END,
                    delivery_otp_hash = COALESCE(delivery_otp_hash, ?),
                    delivery_otp_expires_at = CASE WHEN delivery_otp_hash IS NULL
                        THEN CURRENT_TIMESTAMP + INTERVAL '24 hours' ELSE delivery_otp_expires_at END
                WHERE farmer_order_id = ?
                """, pickupOtp == null ? null : hashOtp(pickupOtp),
                deliveryOtp == null ? null : hashOtp(deliveryOtp), farmerOrderId);
        if (pickupOtp != null) {
            notifyUser(job.farmerUserId(), job.orderId(), farmerOrderId,
                    "Farm pickup verification code", "Share pickup code " + pickupOtp + " with your delivery partner.");
        }
        if (deliveryOtp != null) {
            notifyUser(job.consumerId(), job.orderId(), farmerOrderId,
                    "Delivery verification code", "Share delivery code " + deliveryOtp + " with your delivery partner.");
        }
    }

    private boolean isAllowedTransition(String current, String next) {
        return switch (current) {
            case "RIDER_ASSIGNED" -> "ARRIVED_AT_FARM".equals(next);
            case "ARRIVED_AT_FARM" -> "PICKED_UP".equals(next);
            case "PICKED_UP" -> "OUT_FOR_DELIVERY".equals(next);
            case "OUT_FOR_DELIVERY" -> "ARRIVED_AT_CUSTOMER".equals(next);
            case "ARRIVED_AT_CUSTOMER" -> "DELIVERED".equals(next);
            default -> false;
        };
    }

    private String aggregateOrderStatus(UUID orderId) {
        List<String> statuses = jdbc.queryForList("""
                SELECT fo.status FROM farmer_orders fo
                JOIN order_items oi ON oi.id = fo.order_item_id WHERE oi.order_id = ?
                """, String.class, orderId);
        if (statuses.isEmpty()) {
            return "PENDING";
        }
        if (statuses.stream().allMatch("DELIVERED"::equals)) {
            return "DELIVERED";
        }
        if (statuses.stream().allMatch("REJECTED"::equals)) {
            return "REJECTED";
        }
        if (statuses.stream().anyMatch(status -> "PENDING".equals(status))) {
            return "PENDING";
        }
        return statuses.stream().min((first, second) ->
                Integer.compare(progress(first), progress(second))).orElse("PENDING");
    }

    private int progress(String status) {
        return switch (status) {
            case "PENDING" -> 0;
            case "ACCEPTED" -> 1;
            case "PREPARING" -> 2;
            case "READY_FOR_PICKUP" -> 3;
            case "SEARCHING_RIDER" -> 4;
            case "RIDER_ASSIGNED" -> 5;
            case "ARRIVED_AT_FARM" -> 6;
            case "PICKED_UP", "OUT_FOR_DELIVERY" -> 7;
            case "ARRIVED_AT_CUSTOMER" -> 8;
            case "DELIVERED" -> 9;
            default -> -1;
        };
    }

    private String transitionMessage(String status, String productName) {
        return switch (status) {
            case "ARRIVED_AT_FARM" -> "Your delivery partner has arrived at the farm.";
            case "PICKED_UP" -> "Your " + productName + " order has been picked up.";
            case "OUT_FOR_DELIVERY" -> "Your order is on its way to you.";
            case "ARRIVED_AT_CUSTOMER" -> "Your delivery partner has arrived.";
            case "DELIVERED" -> "Your " + productName + " order has been delivered.";
            default -> "Your delivery status changed to " + status + ".";
        };
    }

    private void notifyUser(UUID userId, UUID orderId, UUID farmerOrderId, String title, String message) {
        jdbc.update("""
                INSERT INTO notifications (user_id, order_id, farmer_order_id, title, message)
                VALUES (?, ?, ?, ?, ?)
                """, userId, orderId, farmerOrderId, title, message);
        events.notification(userId, orderId, title, message);
    }

    private void track(UUID orderId, String previous, String current, UUID actor, String message) {
        jdbc.update("""
                INSERT INTO order_tracking (order_id, previous_status, current_status, updated_by, remarks)
                VALUES (?, ?, ?, ?, ?)
                """, orderId, previous, current, actor, message);
    }

    private Map<String, Object> event(
            String type, UUID orderId, UUID farmerOrderId, String status, String message) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", type);
        if (orderId != null) event.put("orderId", orderId.toString());
        if (farmerOrderId != null) event.put("farmerOrderId", farmerOrderId.toString());
        if (status != null) event.put("status", status);
        if (message != null) event.put("message", message);
        event.put("timestamp", Instant.now().toString());
        return event;
    }

    private SearchOrder mapSearchOrder(ResultSet result, int row) throws SQLException {
        return new SearchOrder(
                result.getString("status"),
                result.getObject("order_id", UUID.class),
                result.getString("order_number"),
                result.getObject("consumer_id", UUID.class),
                result.getObject("farmer_user_id", UUID.class),
                result.getString("farm_name"),
                result.getString("pickup_address"),
                nullableDouble(result, "farm_latitude"),
                nullableDouble(result, "farm_longitude"),
                nullableDouble(result, "delivery_latitude"),
                nullableDouble(result, "delivery_longitude"),
                result.getObject("scheduled_delivery_date", LocalDate.class),
                result.getString("delivery_time_slot"),
                result.getString("product_name"),
                result.getInt("quantity"),
                result.getString("unit"),
                result.getBigDecimal("cod_amount"));
    }

    private OfferAssignment mapAssignment(ResultSet result, int row) throws SQLException {
        return new OfferAssignment(
                result.getObject("farmer_order_id", UUID.class),
                result.getString("offer_status"),
                result.getTimestamp("expires_at").toInstant(),
                result.getString("job_status"),
                result.getObject("order_id", UUID.class),
                result.getString("order_number"),
                result.getObject("consumer_id", UUID.class),
                result.getString("payment_method"),
                result.getObject("farmer_id", UUID.class),
                result.getObject("farmer_user_id", UUID.class),
                result.getString("farm_name"),
                result.getString("product_name"));
    }

    private JobTransition mapJobTransition(ResultSet result, int row) throws SQLException {
        return new JobTransition(
                result.getString("status"),
                result.getString("pickup_otp_hash"),
                nullableInstant(result, "pickup_otp_expires_at"),
                result.getInt("pickup_otp_attempts"),
                result.getString("delivery_otp_hash"),
                nullableInstant(result, "delivery_otp_expires_at"),
                result.getInt("delivery_otp_attempts"),
                result.getObject("order_id", UUID.class),
                result.getString("order_number"),
                result.getString("payment_method"),
                result.getObject("consumer_id", UUID.class),
                result.getObject("farmer_user_id", UUID.class),
                result.getString("product_name"));
    }

    private Instant nullableInstant(ResultSet result, String column) throws SQLException {
        return result.getTimestamp(column) == null ? null : result.getTimestamp(column).toInstant();
    }

    private Double nullableDouble(ResultSet result, String column) throws SQLException {
        Object value = result.getObject(column);
        return value == null ? null : ((Number) value).doubleValue();
    }

    private void requirePartner(UserAccount user) {
        if (user.getRole() != UserRole.DELIVERY_PARTNER || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "An approved delivery partner account is required");
        }
    }

    private void requireAdmin(UserAccount user) {
        if (user.getRole() != UserRole.ADMIN || user.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An active admin account is required");
        }
    }

    private static String newOtp() {
        return String.format("%04d", RANDOM.nextInt(10_000));
    }

    private static String hashOtp(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required to secure delivery OTPs", exception);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double earthRadiusKm = 6371.0088;
        double latitudeDelta = Math.toRadians(lat2 - lat1);
        double longitudeDelta = Math.toRadians(lon2 - lon1);
        double a = Math.sin(latitudeDelta / 2) * Math.sin(latitudeDelta / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(longitudeDelta / 2) * Math.sin(longitudeDelta / 2);
        return earthRadiusKm * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private record SearchOrder(
            String status,
            UUID orderId,
            String orderNumber,
            UUID consumerId,
            UUID farmerUserId,
            String farmName,
            String pickupAddress,
            Double farmLatitude,
            Double farmLongitude,
            Double deliveryLatitude,
            Double deliveryLongitude,
            LocalDate scheduledDeliveryDate,
            String deliveryTimeSlot,
            String productName,
            int quantity,
            String unit,
            BigDecimal codAmount) {
    }

    private record NearbyPartner(UUID id, String name, double latitude, double longitude) {
    }

    private record ReadyForDispatch(UUID farmerOrderId, UUID farmerUserId) {
    }

    private record OfferAssignment(
            UUID farmerOrderId,
            String offerStatus,
            Instant expiresAt,
            String jobStatus,
            UUID orderId,
            String orderNumber,
            UUID consumerId,
            String paymentMethod,
            UUID farmerId,
            UUID farmerUserId,
            String farmName,
            String productName) {
    }

    private record JobTransition(
            String status,
            String pickupOtpHash,
            Instant pickupOtpExpiresAt,
            int pickupOtpAttempts,
            String deliveryOtpHash,
            Instant deliveryOtpExpiresAt,
            int deliveryOtpAttempts,
            UUID orderId,
            String orderNumber,
            String paymentMethod,
            UUID consumerId,
            UUID farmerUserId,
            String productName) {
    }

    private record LocationTarget(UUID orderId, UUID farmerOrderId, Double latitude, Double longitude) {
    }

    public record PartnerProfile(String onlineStatus, String vehicleType, String vehicleRegistration) {
    }

    public record VehicleUpdate(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 40) String vehicleType,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 32) String vehicleRegistration) {
    }

    public record AvailabilityUpdate(@jakarta.validation.constraints.NotNull Boolean online) {
    }

    public record LocationUpdate(
            @jakarta.validation.constraints.NotNull
            @jakarta.validation.constraints.DecimalMin("-90") @jakarta.validation.constraints.DecimalMax("90")
            Double latitude,
            @jakarta.validation.constraints.NotNull
            @jakarta.validation.constraints.DecimalMin("-180") @jakarta.validation.constraints.DecimalMax("180")
            Double longitude,
            @jakarta.validation.constraints.DecimalMin("0") @jakarta.validation.constraints.DecimalMax("360")
            Double heading,
            @jakarta.validation.constraints.DecimalMin("0") @jakarta.validation.constraints.DecimalMax("100")
            Double speedMps) {
    }

    public record OfferResponse(
            UUID offerId,
            UUID farmerOrderId,
            String orderNumber,
            String farmName,
            String pickupAddress,
            String productName,
            int quantity,
            String unit,
            BigDecimal codAmount,
            BigDecimal estimatedEarning,
            double distanceKm,
            Instant expiresAt) {
    }

    public record StatusUpdate(
            @jakarta.validation.constraints.NotBlank String status,
            @jakarta.validation.constraints.Size(min = 4, max = 4) String otp,
            Boolean codCollected) {
    }

    public record EarningsSummary(
            BigDecimal earningsToday,
            BigDecimal codCollectedToday,
            BigDecimal totalEarnings,
            long completedDeliveries) {
    }

    public record TrackingResponse(
            UUID orderId,
            String orderNumber,
            String status,
            String deliveryAddress,
            Double deliveryLatitude,
            Double deliveryLongitude,
            List<TrackingItem> items) {
    }

    public record TrackingItem(
            UUID farmerOrderId,
            String itemStatus,
            String deliveryStatus,
            String productName,
            int quantity,
            String unit,
            String farmName,
            String farmAddress,
            Double farmLatitude,
            Double farmLongitude,
            String farmerName,
            String farmerPhone,
            String riderName,
            String riderPhone,
            String vehicleType,
            Double riderLatitude,
            Double riderLongitude,
            Integer etaMinutes,
            Double deliveryLatitude,
            Double deliveryLongitude,
            LocalDate scheduledDeliveryDate,
            String deliveryTimeSlot,
            String orderNumber,
            String orderStatus,
            String deliveryAddress) {
    }

    public record OnlinePartner(
            UUID partnerId,
            String name,
            String phone,
            String onlineStatus,
            String vehicleType,
            String vehicleRegistration,
            Double latitude,
            Double longitude,
            Instant locationUpdatedAt,
            String tripStatus) {
    }

    public record ActiveDispatch(
            UUID farmerOrderId,
            UUID orderId,
            String orderNumber,
            String status,
            String farmName,
            Double farmLatitude,
            Double farmLongitude,
            String deliveryAddress,
            Double deliveryLatitude,
            Double deliveryLongitude,
            Integer etaMinutes,
            Instant searchStartedAt,
            UUID partnerId,
            String partnerName,
            String partnerPhone) {
    }

    public record ControlTowerSnapshot(List<OnlinePartner> partners, List<ActiveDispatch> activeOrders) {
    }

}
