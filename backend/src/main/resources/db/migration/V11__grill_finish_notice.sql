-- Unseen messages survive a tablet disconnect. Acknowledgement leaves the sale intact.
CREATE TABLE grill_finish_notice (
    order_id bigint PRIMARY KEY REFERENCES orders (id)
);
