-- Откат 000007: удалить журнал plan_change и убрать статус INVALIDATED.
-- Планы в INVALIDATED переводятся в CANCELLED (терминальные статусы оба;
-- старая схема их не различает) — иначе CHECK не пропустит строки.

DROP TABLE plan_change;

UPDATE production_plan
   SET status = 'CANCELLED', updated_at = now()
 WHERE status = 'INVALIDATED';

ALTER TABLE production_plan
    DROP CONSTRAINT chk_production_plan_status,
    ADD  CONSTRAINT chk_production_plan_status
         CHECK (status IN ('PROPOSED', 'ACCEPTED', 'REJECTED', 'CANCELLED'));
