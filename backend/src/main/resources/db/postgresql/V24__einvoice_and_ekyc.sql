-- =============================================================================
-- V24 — Electronic Invoices (e-Invoice) & Guest eKYC Online Check-in
-- =============================================================================

CREATE TABLE IF NOT EXISTS booking_einvoices (
    id             BIGSERIAL PRIMARY KEY,
    booking_id     INTEGER      NOT NULL,
    provider       VARCHAR(32)  NOT NULL,
    invoice_number VARCHAR(64),
    lookup_code    VARCHAR(128),
    pdf_url        VARCHAR(1024),
    tax_code       VARCHAR(64),
    company_name   VARCHAR(255),
    company_address VARCHAR(500),
    buyer_email    VARCHAR(255),
    total_amount   NUMERIC(12, 0) NOT NULL,
    vat_amount     NUMERIC(12, 0) NOT NULL DEFAULT 0,
    status         VARCHAR(32)  NOT NULL DEFAULT 'PENDING',
    issued_at      TIMESTAMP,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_einvoice_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE,
    CONSTRAINT uq_einvoice_booking UNIQUE (booking_id)
);

CREATE TABLE IF NOT EXISTS guest_ekyc_records (
    id               BIGSERIAL PRIMARY KEY,
    booking_id       INTEGER      NOT NULL,
    document_type    VARCHAR(32)  NOT NULL,
    full_name        VARCHAR(255),
    id_number_masked VARCHAR(64)  NOT NULL,
    nationality      VARCHAR(64),
    date_of_birth    VARCHAR(32),
    provider         VARCHAR(32)  NOT NULL,
    provider_ref     VARCHAR(128),
    confidence_score DOUBLE PRECISION,
    verified_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ekyc_booking FOREIGN KEY (booking_id) REFERENCES bookings (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_ekyc_booking ON guest_ekyc_records (booking_id);
