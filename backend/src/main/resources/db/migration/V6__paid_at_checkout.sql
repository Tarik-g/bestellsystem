-- Payment is part of checkout. Preserve the recorded status of existing orders.
ALTER TABLE orders
    ALTER COLUMN payment_status SET DEFAULT 'PAID',
    DROP CONSTRAINT order_request_complete,
    DROP COLUMN initially_paid;
