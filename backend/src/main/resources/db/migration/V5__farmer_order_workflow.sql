CREATE SEQUENCE order_number_seq START WITH 10000;

ALTER TABLE orders
    ADD COLUMN order_number VARCHAR(20),
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN delivered_at TIMESTAMPTZ;

UPDATE orders
SET order_number = 'ORD-' || to_char(nextval('order_number_seq'), 'FM000000')
WHERE order_number IS NULL;

ALTER TABLE orders
    ALTER COLUMN order_number SET NOT NULL,
    ALTER COLUMN order_number SET DEFAULT ('ORD-' || to_char(nextval('order_number_seq'), 'FM000000'));

CREATE UNIQUE INDEX idx_orders_order_number ON orders(order_number);

UPDATE farmer_orders SET status = 'PENDING' WHERE status = 'PLACED';

ALTER TABLE farmer_orders
    ALTER COLUMN status SET DEFAULT 'PENDING',
    ADD COLUMN rejection_reason VARCHAR(500),
    ADD COLUMN tracking_number VARCHAR(120),
    ADD COLUMN courier_partner VARCHAR(120),
    ADD COLUMN expected_delivery_date DATE,
    ADD COLUMN payment_status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD COLUMN delivered_at TIMESTAMPTZ;

CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    order_id UUID REFERENCES orders(id) ON DELETE CASCADE,
    farmer_order_id UUID REFERENCES farmer_orders(id) ON DELETE SET NULL,
    title VARCHAR(180) NOT NULL,
    message TEXT NOT NULL,
    read_status BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_notifications_user_created ON notifications(user_id, created_at DESC);
