INSERT INTO event (name, start_date, end_date, active)
VALUES ('Testfest', CURRENT_DATE, CURRENT_DATE, true);
INSERT INTO product (name, category, price_cents) VALUES ('Köfte', 'FOOD', 600), ('Ayran', 'DRINK', 150);
INSERT INTO event_product (event_id, product_id) SELECT e.id, p.id FROM event e CROSS JOIN product p;
