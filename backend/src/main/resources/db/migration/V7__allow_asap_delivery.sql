ALTER TABLE orders DROP CONSTRAINT ck_orders_delivery_time_slot;

UPDATE orders
SET scheduled_delivery_date = ordered_at::date,
    delivery_time_slot = 'ASAP';

ALTER TABLE orders ADD CONSTRAINT ck_orders_delivery_time_slot
    CHECK (delivery_time_slot IN ('ASAP', 'MORNING', 'MIDDAY', 'AFTERNOON', 'EVENING'));
ALTER TABLE orders ALTER COLUMN delivery_time_slot SET DEFAULT 'ASAP';
