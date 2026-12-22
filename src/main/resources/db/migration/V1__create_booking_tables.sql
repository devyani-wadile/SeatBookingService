-- An event that seats can be booked for.
CREATE TABLE events (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    name       VARCHAR(200) NOT NULL,
    venue      VARCHAR(200) NOT NULL,
    starts_at  DATETIME(6)  NOT NULL,
    created_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_events_starts_at (starts_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- The seats on sale for one event.
CREATE TABLE seats (
    id          BIGINT         NOT NULL AUTO_INCREMENT,
    event_id    BIGINT         NOT NULL,
    row_label   VARCHAR(10)    NOT NULL,
    seat_number INT            NOT NULL,
    price       DECIMAL(10, 2) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_seats_event_row_number (event_id, row_label, seat_number),
    -- Target of the composite foreign key in booking_seats.
    UNIQUE KEY uk_seats_id_event (id, event_id),
    CONSTRAINT fk_seats_event FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT chk_seats_number CHECK (seat_number > 0),
    CONSTRAINT chk_seats_price CHECK (price >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- One customer's booking for one event.
CREATE TABLE bookings (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    event_id       BIGINT       NOT NULL,
    customer_name  VARCHAR(200) NOT NULL,
    customer_email VARCHAR(254) NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'CONFIRMED',
    created_at     DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    -- Target of the composite foreign key in booking_seats.
    UNIQUE KEY uk_bookings_id_event (id, event_id),
    KEY idx_bookings_customer_email (customer_email),
    CONSTRAINT fk_bookings_event FOREIGN KEY (event_id) REFERENCES events (id),
    CONSTRAINT chk_bookings_status CHECK (status IN ('CONFIRMED', 'CANCELLED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- The seats in each booking. event_id is repeated so the foreign keys can
-- guarantee that the booking and the seat belong to the same event.
CREATE TABLE booking_seats (
    id         BIGINT         NOT NULL AUTO_INCREMENT,
    booking_id BIGINT         NOT NULL,
    seat_id    BIGINT         NOT NULL,
    event_id   BIGINT         NOT NULL,
    price_paid DECIMAL(10, 2) NOT NULL,
    -- TRUE while the seat is held; set to NULL when the booking is cancelled.
    -- Unique keys ignore NULLs, so a seat has at most one active booking but
    -- can be booked again after a cancellation, with the history kept.
    active     BOOLEAN        NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    UNIQUE KEY uk_booking_seats_active_seat (seat_id, active),
    UNIQUE KEY uk_booking_seats_booking_seat (booking_id, seat_id),
    CONSTRAINT fk_booking_seats_booking FOREIGN KEY (booking_id, event_id) REFERENCES bookings (id, event_id),
    CONSTRAINT fk_booking_seats_seat FOREIGN KEY (seat_id, event_id) REFERENCES seats (id, event_id),
    CONSTRAINT chk_booking_seats_active CHECK (active IS NULL OR active = TRUE),
    CONSTRAINT chk_booking_seats_price CHECK (price_paid >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
