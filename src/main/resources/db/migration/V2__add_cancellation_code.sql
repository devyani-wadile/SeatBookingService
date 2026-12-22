-- SHA-256 of the secret code given to the customer who made the booking.
-- NULL for bookings made before codes existed: they cannot be cancelled by customers.
ALTER TABLE bookings ADD COLUMN cancellation_code_hash VARCHAR(64) NULL;
