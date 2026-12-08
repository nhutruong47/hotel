-- Manual rollback for V23 (ADR-0013). Refuses while TTLock passcodes are ACTIVE:
-- they still open real doors and this table is the only record of them.
-- Revoke them first (POST /api/v1/smartlock/booking/{id}/revoke).
BEGIN;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM booking_access_codes WHERE provider = 'TTLOCK' AND status = 'ACTIVE') THEN
        RAISE EXCEPTION 'U23 aborted: active TTLock passcodes exist';
    END IF;
END $$;
DROP TABLE IF EXISTS booking_access_codes;
ALTER TABLE rooms DROP COLUMN IF EXISTS smart_lock_device_id;
DELETE FROM flyway_schema_history WHERE version = '23';
COMMIT;
