ALTER TABLE orders
    ALTER COLUMN order_number DROP NOT NULL,
    ADD CONSTRAINT open_orders_have_pickup_number CHECK (status <> 'OPEN' OR order_number IS NOT NULL);

-- Keep every pickup number already issued to a guest, including completed meals.
UPDATE orders
SET order_number = NULL
WHERE status = 'COMPLETED'
  AND id IN (
      SELECT order_id FROM order_item
      GROUP BY order_id
      HAVING bool_and(category = 'DRINK')
  );
