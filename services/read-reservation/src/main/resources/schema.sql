CREATE TABLE IF NOT EXISTS reservations (
    id           TEXT PRIMARY KEY,
    guest_name   TEXT          NOT NULL,
    guest_email  TEXT          NOT NULL DEFAULT '',
    room_type    TEXT          NOT NULL DEFAULT '',
    room_number  TEXT          NOT NULL DEFAULT '',
    check_in     DATE          NOT NULL,
    check_out    DATE          NOT NULL,
    num_guests   INTEGER       NOT NULL DEFAULT 1,
    status       TEXT          NOT NULL DEFAULT 'CONFIRMED',
    total_price  NUMERIC(10,2) NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_res_guest ON reservations (lower(guest_name));
CREATE INDEX IF NOT EXISTS idx_res_checkin ON reservations (check_in);
CREATE INDEX IF NOT EXISTS idx_res_status ON reservations (status);
