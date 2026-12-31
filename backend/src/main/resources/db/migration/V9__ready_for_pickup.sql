ALTER TABLE orders
    ADD COLUMN ready_at timestamptz,
    DROP CONSTRAINT orders_status_check,
    ADD CONSTRAINT orders_status_check CHECK (status IN ('OPEN', 'READY', 'COMPLETED')),
    ADD CONSTRAINT ready_order_has_ticket CHECK (
        status <> 'READY' OR (order_number IS NOT NULL AND ready_at IS NOT NULL)
    );

CREATE OR REPLACE VIEW open_grill_items AS
SELECT o.event_id, o.id AS order_id, o.register, o.order_number, o.created_at,
       i.product_id, i.product_name, i.quantity, o.status
FROM orders o
JOIN order_item i ON i.order_id = o.id
WHERE o.status IN ('OPEN', 'READY') AND i.category = 'FOOD';
