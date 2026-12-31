-- Uncollected V9 orders still need a final tap. Keep their timestamps for history.
UPDATE orders SET status = 'OPEN' WHERE status = 'READY';

ALTER TABLE orders
    DROP CONSTRAINT ready_order_has_ticket,
    DROP CONSTRAINT orders_status_check,
    ADD CONSTRAINT orders_status_check CHECK (status IN ('OPEN', 'COMPLETED'));

CREATE OR REPLACE VIEW open_grill_items AS
SELECT o.event_id, o.id AS order_id, o.register, o.order_number, o.created_at,
       i.product_id, i.product_name, i.quantity, o.status
FROM orders o
JOIN order_item i ON i.order_id = o.id
WHERE o.status = 'OPEN' AND i.category = 'FOOD';
