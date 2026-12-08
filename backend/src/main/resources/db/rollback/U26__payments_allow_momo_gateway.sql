-- Manual rollback for V26 (ADR-0013). Refuses while MoMo payments exist:
-- they are real money and must stay queryable.
BEGIN;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM payments WHERE gateway = 'MOMO') THEN
        RAISE EXCEPTION 'U26 aborted: payments with gateway MOMO exist';
    END IF;
END $$;
ALTER TABLE payments DROP CONSTRAINT IF EXISTS chk_payments_gateway;
ALTER TABLE payments ADD CONSTRAINT chk_payments_gateway
    CHECK (gateway IS NULL OR gateway IN ('STRIPE', 'VNPAY', 'VIETQR', 'SEPAY', 'MOCK'));
DELETE FROM flyway_schema_history WHERE version = '26';
COMMIT;
