CREATE TABLE event (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL,
    event_date date NOT NULL,
    active boolean NOT NULL DEFAULT false
);

CREATE UNIQUE INDEX one_active_event ON event (active) WHERE active;

CREATE TABLE product (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name text NOT NULL,
    category text NOT NULL CHECK (category IN ('FOOD', 'DRINK')),
    price_cents integer NOT NULL CHECK (price_cents > 0),
    active boolean NOT NULL DEFAULT true
);

CREATE TABLE event_product (
    event_id bigint NOT NULL REFERENCES event,
    product_id bigint NOT NULL REFERENCES product,
    active boolean NOT NULL DEFAULT true,
    PRIMARY KEY (event_id, product_id)
);

CREATE TABLE orders (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id bigint NOT NULL REFERENCES event,
    register text NOT NULL CHECK (register IN ('F', 'M')),
    order_number integer NOT NULL CHECK (order_number > 0),
    status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'COMPLETED', 'CANCELLED')),
    payment_status text NOT NULL DEFAULT 'UNPAID' CHECK (payment_status IN ('UNPAID', 'PAID')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at timestamptz,
    cancelled_at timestamptz,
    UNIQUE (event_id, id),
    UNIQUE (event_id, register, order_number)
);

CREATE TABLE order_item (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id bigint NOT NULL,
    order_id bigint NOT NULL,
    product_id bigint NOT NULL,
    product_name text NOT NULL,
    category text NOT NULL CHECK (category IN ('FOOD', 'DRINK')),
    unit_price_cents integer NOT NULL CHECK (unit_price_cents > 0),
    quantity integer NOT NULL CHECK (quantity > 0),
    FOREIGN KEY (event_id, order_id) REFERENCES orders (event_id, id),
    FOREIGN KEY (event_id, product_id) REFERENCES event_product (event_id, product_id)
);

CREATE INDEX open_orders_by_event ON orders (event_id, created_at, id) WHERE status = 'OPEN';
CREATE INDEX items_by_order ON order_item (order_id);
CREATE INDEX items_by_offer ON order_item (event_id, product_id);

CREATE VIEW open_grill_items AS
SELECT o.event_id, o.id AS order_id, o.register, o.order_number, o.created_at,
       i.product_id, i.product_name, i.quantity
FROM orders o
JOIN order_item i ON i.order_id = o.id
WHERE o.status = 'OPEN' AND i.category = 'FOOD';
