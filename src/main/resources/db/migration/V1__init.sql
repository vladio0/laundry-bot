-- Laundry 706 schema v2. Legacy tables (app_user, laundry_booking) are left untouched.

CREATE TABLE users (
    id          BIGSERIAL PRIMARY KEY,
    telegram_id BIGINT      NOT NULL UNIQUE,
    username    VARCHAR(64),
    first_name  VARCHAR(128),
    banned      BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE bookings (
    id           BIGSERIAL PRIMARY KEY,
    telegram_id  BIGINT      NOT NULL REFERENCES users (telegram_id),
    booking_date DATE        NOT NULL,
    start_hour   SMALLINT    NOT NULL CHECK (start_hour BETWEEN 0 AND 23),
    status       VARCHAR(20) NOT NULL,
    payment_code VARCHAR(16) NOT NULL UNIQUE,
    price_uah    INTEGER     NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    paid_at      TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,
    payment_ref  VARCHAR(64)
);

-- A slot can hold only one live booking; this also protects against double-booking races.
CREATE UNIQUE INDEX bookings_one_live_per_slot
    ON bookings (booking_date, start_hour)
    WHERE status IN ('PENDING_PAYMENT', 'PAID');

CREATE INDEX bookings_by_user ON bookings (telegram_id, booking_date);

-- start_hour NULL means the whole day is closed.
CREATE TABLE slot_blocks (
    id         BIGSERIAL PRIMARY KEY,
    block_date DATE         NOT NULL,
    start_hour SMALLINT CHECK (start_hour BETWEEN 0 AND 23),
    reason     VARCHAR(200),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX slot_blocks_by_date ON slot_blocks (block_date);

-- Every Monobank statement item we have seen, so a re-sent webhook is never applied twice.
CREATE TABLE payments (
    statement_id VARCHAR(64) PRIMARY KEY,
    account      VARCHAR(64),
    amount_uah   NUMERIC(12, 2) NOT NULL,
    comment      TEXT,
    booking_id   BIGINT REFERENCES bookings (id),
    received_at  TIMESTAMPTZ    NOT NULL DEFAULT now()
);
