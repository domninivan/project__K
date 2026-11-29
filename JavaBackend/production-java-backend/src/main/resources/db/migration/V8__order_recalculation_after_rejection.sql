-- Retain the rejected plan as a durable baseline while a replacement is calculated.
ALTER TABLE production_order DROP CONSTRAINT production_order_go_plan_link_check;

ALTER TABLE production_order ADD CONSTRAINT production_order_go_plan_link_check CHECK (
    (calculation_state = 'LINKED' AND go_plan_id IS NOT NULL AND go_plan_status IS NOT NULL)
    OR (calculation_state <> 'LINKED' AND go_plan_id IS NULL AND go_plan_status IS NULL)
    OR (calculation_state <> 'LINKED' AND go_plan_id IS NOT NULL AND go_plan_status IS NOT NULL AND go_plan_status = 'REJECTED'
        AND proposal_status = 'REJECTED' AND proposal_plan_id IS NOT NULL AND proposal_plan_id = go_plan_id));
