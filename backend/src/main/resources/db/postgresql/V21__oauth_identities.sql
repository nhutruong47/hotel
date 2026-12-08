-- =============================================================================
-- V21 — OAuth2 social login identities (Google, Apple)
-- =============================================================================

CREATE TABLE IF NOT EXISTS user_oauth_identities (
    id               BIGSERIAL PRIMARY KEY,
    user_id          INTEGER      NOT NULL,
    provider         VARCHAR(32)  NOT NULL,
    provider_user_id VARCHAR(255) NOT NULL,
    email            VARCHAR(255),
    created_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_oauth_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT uq_oauth_provider_subject UNIQUE (provider, provider_user_id)
);

CREATE INDEX IF NOT EXISTS idx_oauth_user_id ON user_oauth_identities (user_id);
