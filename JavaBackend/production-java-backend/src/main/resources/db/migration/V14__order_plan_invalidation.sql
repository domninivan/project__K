ALTER TABLE production_order
 ADD COLUMN invalidation_reason VARCHAR(100),
 ADD COLUMN invalidated_at TIMESTAMP WITH TIME ZONE,
 ADD COLUMN previous_planned_finish_at TIMESTAMP WITH TIME ZONE,
 ADD COLUMN recalculation_command_id VARCHAR(36),
 ADD COLUMN recalculation_previous_plan_id INTEGER,
 ADD COLUMN recalculation_request TEXT;
ALTER TABLE production_order DROP CONSTRAINT production_order_go_plan_status_check;
ALTER TABLE production_order ADD CONSTRAINT production_order_go_plan_status_check CHECK (
 go_plan_status IN ('PROPOSED','ACCEPTED','REJECTED','CANCELLED','INVALIDATED'));
ALTER TABLE production_order DROP CONSTRAINT production_order_go_plan_link_check;
ALTER TABLE production_order ADD CONSTRAINT production_order_go_plan_link_check CHECK (
 (calculation_state='LINKED' AND go_plan_id IS NOT NULL AND go_plan_status IS NOT NULL)
 OR (calculation_state<>'LINKED' AND go_plan_id IS NULL AND go_plan_status IS NULL)
 OR (calculation_state<>'LINKED' AND go_plan_id IS NOT NULL AND go_plan_status IS NOT NULL AND go_plan_status='INVALIDATED')
 OR (calculation_state<>'LINKED' AND go_plan_id IS NOT NULL AND go_plan_status IS NOT NULL AND go_plan_status='REJECTED'
     AND proposal_status='REJECTED' AND proposal_plan_id IS NOT NULL AND proposal_plan_id=go_plan_id));
ALTER TABLE production_order ADD CONSTRAINT production_order_recalculation_check CHECK (
 (recalculation_command_id IS NULL AND recalculation_previous_plan_id IS NULL AND recalculation_request IS NULL)
 OR (recalculation_command_id IS NOT NULL AND recalculation_previous_plan_id IS NOT NULL AND recalculation_previous_plan_id>0 AND recalculation_request IS NOT NULL));
