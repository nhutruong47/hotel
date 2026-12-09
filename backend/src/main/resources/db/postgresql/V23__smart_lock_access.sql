-- =============================================================================
-- V23 — Smart Lock & Self Check-in Access Codes (TTLock / Yale)
-- =============================================================================

ALTER TABLE rooms ADD COLUMN IF NOT EXISTS smart_lock_device_id VARCHAR(128);

CREATE TABLE IF NOT EXISTS booking_access_codes (
    id                 BIGSERIAL PRIMARY KEY,
    booking_id         INTEGER      NOT NULL,
    room_id            INTEGER      NOT NULL,
    provider           VARCHAR(32)  NOT NULL,
    external_code_id   VARCHAR(128),
    pin_code           VARCHAR(32)  NOT NULL,
    valid_from         TIMESTAMP    NOT NULL,
    valid_to           TIMESTAMP    NOT NULL,
    status             VARCHAR(32)  NOT NULL DEFAULT 'ACTIVE',
    created_at         TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at         TIMESTAMP,
    CONSTRAINT fk_access_code_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE,
    CONSTRAINT fk_access_code_room FOREIGN KEY (room_id) REFERENCES rooms (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_access_code_booking ON booking_access_codes (booking_id);
