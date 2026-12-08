-- =============================================================================
-- V26 — Allow the MoMo gateway on payments (ADR-0013)
--
-- V17 restricted payments.gateway to the gateways known at the time. The MoMo
-- IPN (DomesticPaymentApi) records payments with gateway = 'MOMO', which the
-- old CHECK rejects on PostgreSQL. Widening a CHECK touches no rows.
--
-- Rollback (only while no MoMo payment exists):
--   ALTER TABLE payments DROP CONSTRAINT chk_payments_gateway;
--   ALTER TABLE payments ADD CONSTRAINT chk_payments_gateway
--       CHECK (gateway IS NULL OR gateway IN ('STRIPE', 'VNPAY', 'VIETQR', 'SEPAY', 'MOCK'));
-- =============================================================================

ALTER TABLE payments DROP CONSTRAINT IF EXISTS chk_payments_gateway;
ALTER TABLE payments ADD CONSTRAINT chk_payments_gateway
    CHECK (gateway IS NULL OR gateway IN ('STRIPE', 'VNPAY', 'MOMO', 'VIETQR', 'SEPAY', 'MOCK'));
