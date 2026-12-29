ALTER TABLE event_product
    ADD COLUMN price_override_cents integer CHECK (price_override_cents > 0);

CREATE VIEW event_menu AS
SELECT ep.event_id, p.id AS product_id, p.name, p.category,
       COALESCE(ep.price_override_cents, p.price_cents) AS price_cents
FROM event_product ep
JOIN product p ON p.id = ep.product_id
WHERE ep.active AND p.active;
