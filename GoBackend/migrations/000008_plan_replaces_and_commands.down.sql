-- Откат 000008: убрать журнал команд, индекс активных планов и колонку
-- replaces_plan_id (ссылочная целостность истории замен теряется вместе
-- с колонкой; статусы планов не меняются).

DROP TABLE planning_command;

DROP INDEX IF EXISTS uq_production_plan_active_order;

ALTER TABLE production_plan
    DROP CONSTRAINT chk_production_plan_replaces_self,
    DROP CONSTRAINT uq_production_plan_replaces,
    DROP COLUMN replaces_plan_id;
