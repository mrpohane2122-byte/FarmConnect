ALTER TABLE users DROP CONSTRAINT IF EXISTS ck_users_role;
ALTER TABLE users ADD CONSTRAINT ck_users_role
    CHECK (role IN ('ADMIN', 'FARMER', 'CONSUMER', 'DELIVERY_PARTNER'));

ALTER TABLE orders
    ADD COLUMN scheduled_delivery_date DATE NOT NULL DEFAULT CURRENT_DATE,
    ADD COLUMN delivery_time_slot VARCHAR(16) NOT NULL DEFAULT 'MORNING',
    ADD CONSTRAINT ck_orders_delivery_time_slot
        CHECK (delivery_time_slot IN ('MORNING', 'MIDDAY', 'AFTERNOON', 'EVENING'));

CREATE TABLE delivery_jobs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    farmer_order_id UUID NOT NULL UNIQUE REFERENCES farmer_orders(id) ON DELETE CASCADE,
    partner_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    status VARCHAR(24) NOT NULL DEFAULT 'ASSIGNED'
        CHECK (status IN ('ASSIGNED', 'OUT_FOR_DELIVERY', 'DELIVERED')),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    picked_up_at TIMESTAMPTZ,
    delivered_at TIMESTAMPTZ
);
CREATE INDEX idx_delivery_jobs_partner_status ON delivery_jobs(partner_id, status, assigned_at DESC);
