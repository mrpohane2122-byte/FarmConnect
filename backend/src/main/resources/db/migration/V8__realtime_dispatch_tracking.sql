ALTER TABLE orders
    ADD COLUMN delivery_latitude NUMERIC(9, 6),
    ADD COLUMN delivery_longitude NUMERIC(9, 6),
    ADD CONSTRAINT ck_orders_delivery_coordinates_pair
        CHECK ((delivery_latitude IS NULL) = (delivery_longitude IS NULL));

CREATE TABLE delivery_partner_profiles (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    online_status VARCHAR(12) NOT NULL DEFAULT 'OFFLINE'
        CHECK (online_status IN ('ONLINE', 'OFFLINE')),
    vehicle_type VARCHAR(40),
    vehicle_registration VARCHAR(32),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO delivery_partner_profiles (user_id)
SELECT id FROM users WHERE role = 'DELIVERY_PARTNER'
ON CONFLICT (user_id) DO NOTHING;

CREATE TABLE rider_locations (
    partner_id UUID PRIMARY KEY REFERENCES delivery_partner_profiles(user_id) ON DELETE CASCADE,
    latitude NUMERIC(9, 6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude NUMERIC(9, 6) NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    heading NUMERIC(6, 2),
    speed_mps NUMERIC(7, 3),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_rider_locations_updated ON rider_locations(updated_at);

ALTER TABLE delivery_jobs ALTER COLUMN partner_id DROP NOT NULL;
ALTER TABLE delivery_jobs DROP CONSTRAINT delivery_jobs_status_check;
UPDATE delivery_jobs SET status = 'RIDER_ASSIGNED' WHERE status = 'ASSIGNED';
ALTER TABLE delivery_jobs
    ADD CONSTRAINT ck_delivery_jobs_status
        CHECK (status IN (
            'SEARCHING_RIDER', 'RIDER_ASSIGNED', 'ARRIVED_AT_FARM', 'PICKED_UP',
            'OUT_FOR_DELIVERY', 'ARRIVED_AT_CUSTOMER', 'DELIVERED'
        )),
    ALTER COLUMN status SET DEFAULT 'SEARCHING_RIDER',
    ADD COLUMN pickup_otp_hash VARCHAR(64),
    ADD COLUMN pickup_otp_expires_at TIMESTAMPTZ,
    ADD COLUMN pickup_otp_verified_at TIMESTAMPTZ,
    ADD COLUMN pickup_otp_attempts SMALLINT NOT NULL DEFAULT 0,
    ADD COLUMN delivery_otp_hash VARCHAR(64),
    ADD COLUMN delivery_otp_expires_at TIMESTAMPTZ,
    ADD COLUMN delivery_otp_verified_at TIMESTAMPTZ,
    ADD COLUMN delivery_otp_attempts SMALLINT NOT NULL DEFAULT 0,
    ADD COLUMN cod_collection_confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN delivery_earning NUMERIC(8, 2) NOT NULL DEFAULT 65.00,
    ADD COLUMN eta_minutes INTEGER,
    ADD COLUMN arrived_at_farm TIMESTAMPTZ,
    ADD COLUMN arrived_at_customer TIMESTAMPTZ;

CREATE TABLE dispatch_offers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    farmer_order_id UUID NOT NULL REFERENCES farmer_orders(id) ON DELETE CASCADE,
    partner_id UUID NOT NULL REFERENCES delivery_partner_profiles(user_id) ON DELETE CASCADE,
    offered_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'ACCEPTED', 'REJECTED', 'EXPIRED')),
    responded_at TIMESTAMPTZ,
    UNIQUE (farmer_order_id, partner_id, offered_at)
);
CREATE INDEX idx_dispatch_offers_partner_open
    ON dispatch_offers(partner_id, expires_at) WHERE status = 'OPEN';
CREATE INDEX idx_dispatch_offers_order_open
    ON dispatch_offers(farmer_order_id, expires_at) WHERE status = 'OPEN';
CREATE UNIQUE INDEX idx_dispatch_offers_one_open_per_partner
    ON dispatch_offers(farmer_order_id, partner_id) WHERE status = 'OPEN';

CREATE INDEX idx_delivery_jobs_active
    ON delivery_jobs(status, assigned_at DESC)
    WHERE status <> 'DELIVERED';

CREATE TABLE push_subscriptions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    endpoint TEXT NOT NULL UNIQUE,
    p256dh_key TEXT NOT NULL,
    auth_secret TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_push_subscriptions_user ON push_subscriptions(user_id);
