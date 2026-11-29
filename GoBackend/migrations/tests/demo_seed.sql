-- psql -v ON_ERROR_STOP=1 -f GoBackend/migrations/tests/demo_seed.sql <isolated-db>
-- All changes, including the test schema, are rolled back.
\set ON_ERROR_STOP on
BEGIN;
CREATE SCHEMA demo_seed_migration_test;
SET LOCAL search_path = demo_seed_migration_test;
\ir ../000001_create_work_center.up.sql
\ir ../000002_seed_work_center.up.sql
\ir ../000003_create_planning.up.sql
\ir ../000004_seed_planning_fixture.up.sql
DO $$ BEGIN
    IF (SELECT count(*) FROM production_plan) <> 3 THEN RAISE EXCEPTION 'Missing original fixture'; END IF;
END $$;
\ir ../000005_remove_synthetic_plans.up.sql
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM production_plan) OR EXISTS (SELECT 1 FROM production_plan_item)
        OR EXISTS (SELECT 1 FROM scheduled_operation) THEN RAISE EXCEPTION 'Synthetic plans remain'; END IF;
    IF NOT EXISTS (SELECT 1 FROM work_center_schedule) THEN RAISE EXCEPTION 'Calendars lost'; END IF;
END $$;
ROLLBACK;

BEGIN;
CREATE SCHEMA demo_seed_migration_test;
SET LOCAL search_path = demo_seed_migration_test;
\ir ../000001_create_work_center.up.sql
\ir ../000002_seed_work_center.up.sql
\ir ../000003_create_planning.up.sql
\ir ../000004_seed_planning_fixture.up.sql
-- Same external order ID is not sufficient to delete a plan.
INSERT INTO production_plan(external_order_id,due_date,priority,status)
VALUES (7,CURRENT_DATE+30,'MEDIUM','PROPOSED');
-- A changed operation means this is no longer the untouched fixture.
UPDATE scheduled_operation SET finish_at=finish_at+INTERVAL '1 minute' WHERE external_operation_id=1701;
CREATE TEMP TABLE preserved_plans AS
SELECT to_jsonb(pp) AS data FROM production_plan pp WHERE external_order_id=7;
\ir ../000005_remove_synthetic_plans.up.sql
\ir ../000005_remove_synthetic_plans.up.sql
DO $$ DECLARE next_id int; BEGIN
    IF (SELECT count(*) FROM production_plan) <> 2 OR EXISTS (
        SELECT data FROM preserved_plans EXCEPT SELECT to_jsonb(pp) FROM production_plan pp
    ) THEN RAISE EXCEPTION 'Actual or modified plans were changed'; END IF;
    IF NOT EXISTS (SELECT 1 FROM scheduled_operation WHERE external_operation_id=1701) THEN
        RAISE EXCEPTION 'Modified operation was deleted'; END IF;
    INSERT INTO production_plan(external_order_id,due_date,priority,status)
        VALUES (999,CURRENT_DATE+30,'MEDIUM','PROPOSED') RETURNING id INTO next_id;
    IF next_id <= 4 THEN RAISE EXCEPTION 'Sequence was reset'; END IF;
END $$;
ROLLBACK;
