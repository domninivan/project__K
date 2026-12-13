CREATE TABLE manager_notification (
 id BIGSERIAL PRIMARY KEY,
 manager_id BIGINT NOT NULL REFERENCES app_user(id),
 order_id INTEGER NOT NULL REFERENCES production_order(id),
 plan_id INTEGER NOT NULL CHECK (plan_id>0),
 type VARCHAR(32) NOT NULL CHECK(type IN ('PLAN_INVALIDATED','ORDER_DATE_CHANGED')),
 old_date DATE,
 new_date DATE,
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 read_at TIMESTAMPTZ,
 UNIQUE(manager_id,order_id,plan_id,type)
);
CREATE INDEX manager_notification_inbox ON manager_notification(manager_id,created_at DESC,id DESC);
