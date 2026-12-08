-- Manual rollback for V21 (ADR-0013). Accounts stay; users who only ever signed
-- in with Google/Apple must use "forgot password" afterwards.
BEGIN;
DROP TABLE IF EXISTS user_oauth_identities;
DELETE FROM flyway_schema_history WHERE version = '21';
COMMIT;
