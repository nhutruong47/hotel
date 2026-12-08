-- =============================================================================
-- V25 — External API Audit & Webhook Delivery Log
-- =============================================================================

CREATE TABLE IF NOT EXISTS external_api_audit_logs (
    id            BIGSERIAL PRIMARY KEY,
    provider      VARCHAR(64)  NOT NULL,
    operation     VARCHAR(128) NOT NULL,
    direction     VARCHAR(16)  NOT NULL DEFAULT 'OUTBOUND',
    status        VARCHAR(32)  NOT NULL,
    http_status   INTEGER,
    reference_id  VARCHAR(128),
    summary       VARCHAR(500),
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_ext_audit_provider ON external_api_audit_logs (provider, created_at DESC);
