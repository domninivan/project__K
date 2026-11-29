-- Shared development/demo accounts. Passwords are documented in docs/DEMO_DATA.md.
-- Existing accounts, including their passwords, roles and active flags, are preserved.
INSERT INTO app_user (full_name, username, password_hash, role)
VALUES
    ('Демо клиент', 'demo_client', '$2a$10$pdm9sQGPRD1zKY74vXIPbOg7CdXIXL.SIMUs3QDrwJ4S9qKE8QcBS', 'CLIENT'),
    ('Демо планировщик', 'demo_planner', '$2a$10$ltfgMEPG8EMZ18iff9x3LOZA.xLXM/khLuGWBnjYed6mxCsmV3.KO', 'PLANNER')
ON CONFLICT (username) DO NOTHING;

-- Adopt only unchanged, unowned V4 fixtures. Never reset an actual calculated order.
UPDATE production_order o
SET client_id = u.id, due_date = CURRENT_DATE + 30, priority = 'MEDIUM'
FROM app_user u
WHERE u.username = 'demo_client' AND u.role = 'CLIENT' AND u.active
  AND o.client_id IS NULL AND o.status = 'NEW'
  AND o.calculation_state = 'NOT_CALCULATED' AND o.go_plan_id IS NULL
  AND o.proposal_status = 'NONE' AND o.cancellation_state = 'NONE'
  AND ((o.comment = 'DEMO_ORDER_001' AND o.due_date = DATE '2026-11-15' AND o.priority = 'MEDIUM')
    OR (o.comment = 'DEMO_ORDER_002' AND o.due_date = DATE '2026-11-20' AND o.priority = 'HIGH'))
  AND (SELECT count(*) FROM production_order_item i WHERE i.order_id = o.id) = 2
  AND NOT EXISTS (
      SELECT 1 FROM production_order_item i JOIN product p ON p.id = i.product_id
      WHERE i.order_id = o.id AND NOT (
          (o.comment = 'DEMO_ORDER_001' AND ((p.title = 'Вал приводной' AND i.quantity = 100)
              OR (p.title = 'Втулка' AND i.quantity = 50)))
          OR (o.comment = 'DEMO_ORDER_002' AND ((p.title = 'Шестерня' AND i.quantity = 30)
              OR (p.title = 'Кронштейн' AND i.quantity = 20)))))
  AND NOT EXISTS (
      SELECT 1 FROM order_item_operation op JOIN production_order_item i ON i.id = op.order_item_id
      WHERE i.order_id = o.id);

-- Also works on installations whose old demo orders were manually removed.
WITH inserted AS (
    INSERT INTO production_order (client_id, due_date, priority, status, comment)
    SELECT u.id, CURRENT_DATE + 30, 'MEDIUM', 'NEW', v.comment
    FROM app_user u CROSS JOIN (VALUES ('DEMO_ORDER_001'), ('DEMO_ORDER_002')) v(comment)
    WHERE u.username = 'demo_client' AND u.role = 'CLIENT' AND u.active
      AND NOT EXISTS (SELECT 1 FROM production_order o WHERE o.comment = v.comment)
    RETURNING id, comment
)
INSERT INTO production_order_item (order_id, product_id, quantity)
SELECT o.id, p.id, v.quantity
FROM inserted o
JOIN (VALUES
    ('DEMO_ORDER_001', 'Вал приводной', 100), ('DEMO_ORDER_001', 'Втулка', 50),
    ('DEMO_ORDER_002', 'Шестерня', 30), ('DEMO_ORDER_002', 'Кронштейн', 20)
) v(comment, title, quantity) ON v.comment = o.comment
JOIN product p ON p.title = v.title;

-- Plan IDs, route snapshots and agreement fields are deliberately left empty.
-- The first calculation through Java creates a snapshot and requests a real Go plan.
