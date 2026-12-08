-- Manual rollback for V22 (ADR-0013). OTA blocks stop restricting availability
-- once dropped: re-check upcoming OTA reservations by hand before running this.
BEGIN;
DROP TABLE IF EXISTS external_calendar_blocks;
DROP TABLE IF EXISTS room_external_calendars;
DELETE FROM flyway_schema_history WHERE version = '22';
COMMIT;
