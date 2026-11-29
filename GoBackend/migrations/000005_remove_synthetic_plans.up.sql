-- Remove only the exact, unchanged fixture from 000004. Preserve real Go calculations,
-- work centers and calendars. Do not restart sequences: existing Java links may use them.
WITH fixture(external_order_id, priority, finish_at, item_id, product_id) AS (
    VALUES (7, 'MEDIUM', TIMESTAMPTZ '2026-11-12 16:00:00+03', 270, 1),
           (8, 'MEDIUM', TIMESTAMPTZ '2026-11-12 18:00:00+03', 301, 2),
           (12, 'LOW', TIMESTAMPTZ '2026-11-12 14:00:00+03', 410, 4)
), expected_ops(order_id, op_id, operation_type, code, start_at, finish_at) AS (
    VALUES
    (8, 1801, 'CUTTING', 'CUT-001', '2026-11-12 09:00:00+03', '2026-11-12 12:00:00+03'),
    (8, 1802, 'CUTTING', 'CUT-001', '2026-11-12 14:00:00+03', '2026-11-12 18:00:00+03'),
    (12, 1901, 'CUTTING', 'CUT-002', '2026-11-12 09:00:00+03', '2026-11-12 11:00:00+03'),
    (12, 1902, 'CUTTING', 'CUT-002', '2026-11-12 13:00:00+03', '2026-11-12 14:00:00+03'),
    (7, 1701, 'TURNING', 'TURN-001', '2026-11-12 09:00:00+03', '2026-11-12 12:00:00+03'),
    (7, 1702, 'TURNING', 'TURN-002', '2026-11-12 09:00:00+03', '2026-11-12 13:00:00+03'),
    (7, 1703, 'TURNING', 'TURN-001', '2026-11-12 12:30:00+03', '2026-11-12 16:00:00+03'),
    (8, 1803, 'MILLING', 'MILL-001', '2026-11-12 09:00:00+03', '2026-11-12 12:00:00+03'),
    (8, 1804, 'MILLING', 'MILL-001', '2026-11-12 15:00:00+03', '2026-11-12 18:00:00+03'),
    (8, 1805, 'GRINDING', 'GRIND-001', '2026-11-12 09:00:00+03', '2026-11-12 10:00:00+03')
)
DELETE FROM production_plan pp USING fixture f
WHERE pp.external_order_id = f.external_order_id AND pp.priority = f.priority
  AND pp.due_date = DATE '2026-11-20' AND pp.status = 'ACCEPTED' AND pp.on_time
  AND pp.planned_start_at = TIMESTAMPTZ '2026-11-12 09:00:00+03'
  AND pp.planned_finish_at = f.finish_at
  AND (SELECT count(*) FROM production_plan_item i WHERE i.production_plan_id = pp.id) = 1
  AND EXISTS (SELECT 1 FROM production_plan_item i WHERE i.production_plan_id = pp.id
      AND i.external_order_item_id = f.item_id AND i.external_product_id = f.product_id
      AND i.quantity = 10 AND i.planned_start_at = pp.planned_start_at
      AND i.planned_finish_at = pp.planned_finish_at)
  AND (SELECT count(*) FROM scheduled_operation op
       JOIN production_plan_item i ON i.id = op.production_plan_item_id
       WHERE i.production_plan_id = pp.id) = (SELECT count(*) FROM expected_ops e WHERE e.order_id = f.external_order_id)
  AND NOT EXISTS (
      SELECT e.op_id, 1, e.operation_type, wc.id, e.start_at::timestamptz, e.finish_at::timestamptz
      FROM expected_ops e JOIN work_center wc ON wc.code = e.code WHERE e.order_id = f.external_order_id
      EXCEPT
      SELECT op.external_operation_id, op.sequence_number, op.operation_type, op.work_center_id, op.start_at, op.finish_at
      FROM scheduled_operation op JOIN production_plan_item i ON i.id = op.production_plan_item_id
      WHERE i.production_plan_id = pp.id);
