ALTER TABLE event RENAME COLUMN event_date TO start_date;
ALTER TABLE event ADD COLUMN end_date date;

UPDATE event SET end_date = start_date;
ALTER TABLE event ALTER COLUMN end_date SET NOT NULL;
ALTER TABLE event ADD CONSTRAINT event_dates_in_order CHECK (end_date >= start_date);
