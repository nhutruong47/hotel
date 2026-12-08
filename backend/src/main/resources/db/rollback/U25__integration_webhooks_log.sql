-- Manual rollback for V25 (ADR-0013). Drops the external API audit trail;
-- export it first if it is still needed (e.g. COPY external_api_audit_logs TO ...).
BEGIN;
DROP TABLE IF EXISTS external_api_audit_logs;
DELETE FROM flyway_schema_history WHERE version = '25';
COMMIT;
