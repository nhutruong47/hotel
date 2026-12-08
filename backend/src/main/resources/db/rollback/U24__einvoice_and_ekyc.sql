-- Manual rollback for V24 (ADR-0013). Refuses while a real (non-sandbox) VAT
-- invoice exists: issued invoices are accounting records and must be retained.
-- eKYC rows hold guest personal data (name, date of birth, nationality, masked ID
-- number): dropping them is irreversible, so export first only if a legal hold applies.
BEGIN;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM booking_einvoices WHERE provider <> 'SANDBOX' AND status = 'ISSUED') THEN
        RAISE EXCEPTION 'U24 aborted: issued VAT e-invoices exist';
    END IF;
END $$;
DROP TABLE IF EXISTS guest_ekyc_records;
DROP TABLE IF EXISTS booking_einvoices;
DELETE FROM flyway_schema_history WHERE version = '24';
COMMIT;
