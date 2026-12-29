CREATE FUNCTION prevent_order_deletion() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Bestellungen und ihre Positionen dürfen nicht gelöscht werden.'
        USING ERRCODE = '23000';
END;
$$;

CREATE TRIGGER protect_orders
    BEFORE DELETE OR TRUNCATE ON orders
    FOR EACH STATEMENT EXECUTE FUNCTION prevent_order_deletion();

CREATE TRIGGER protect_order_items
    BEFORE DELETE OR TRUNCATE ON order_item
    FOR EACH STATEMENT EXECUTE FUNCTION prevent_order_deletion();
