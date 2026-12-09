-- =============================================================================
-- V22 — OTA Channel Manager & iCal 2-Way Calendar Sync
-- =============================================================================

CREATE TABLE IF NOT EXISTS room_external_calendars (
    id              BIGSERIAL PRIMARY KEY,
    room_id         INTEGER      NOT NULL,
    channel_name    VARCHAR(64)  NOT NULL,
    ical_import_url VARCHAR(1024),
    export_token    VARCHAR(128) NOT NULL,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    last_synced_at  TIMESTAMP,
    sync_status     VARCHAR(32)  NOT NULL DEFAULT 'IDLE',
    last_error      VARCHAR(500),
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ext_cal_room FOREIGN KEY (room_id) REFERENCES rooms (id) ON DELETE CASCADE,
    CONSTRAINT uq_ext_cal_export_token UNIQUE (export_token)
);

CREATE INDEX IF NOT EXISTS idx_ext_cal_room ON room_external_calendars (room_id);

CREATE TABLE IF NOT EXISTS external_calendar_blocks (
    id           BIGSERIAL PRIMARY KEY,
    room_id      INTEGER      NOT NULL,
    calendar_id  BIGINT,
    source       VARCHAR(64)  NOT NULL,
    external_uid VARCHAR(255) NOT NULL,
    summary      VARCHAR(255),
    start_date   DATE         NOT NULL,
    end_date     DATE         NOT NULL,
    synced_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ext_block_room FOREIGN KEY (room_id) REFERENCES rooms (id) ON DELETE CASCADE,
    CONSTRAINT fk_ext_block_cal FOREIGN KEY (calendar_id) REFERENCES room_external_calendars (id) ON DELETE CASCADE,
    CONSTRAINT uq_ext_block_room_uid UNIQUE (room_id, external_uid),
    CONSTRAINT chk_ext_block_dates CHECK (end_date >= start_date)
);

CREATE INDEX IF NOT EXISTS idx_ext_block_room_dates ON external_calendar_blocks (room_id, start_date, end_date);
