ALTER TABLE orders
    DROP CONSTRAINT orders_status_check,
    ADD CONSTRAINT orders_status_check CHECK (status IN ('OPEN', 'COMPLETED')),
    DROP COLUMN cancelled_at;
