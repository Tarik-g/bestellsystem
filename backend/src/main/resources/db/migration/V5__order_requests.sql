-- Existing orders predate client-generated request keys.
ALTER TABLE orders
    ADD COLUMN request_id uuid,
    ADD COLUMN initially_paid boolean,
    ADD CONSTRAINT order_request_complete CHECK ((request_id IS NULL) = (initially_paid IS NULL));
ALTER TABLE orders ADD CONSTRAINT unique_order_request UNIQUE (event_id, register, request_id);
