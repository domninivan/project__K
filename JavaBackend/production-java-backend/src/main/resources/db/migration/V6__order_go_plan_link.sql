ALTER TABLE production_order
    ADD COLUMN calculation_state VARCHAR(20) NOT NULL DEFAULT 'NOT_CALCULATED',
    ADD COLUMN go_plan_id INTEGER,
    ADD COLUMN go_plan_status VARCHAR(20),
    ADD COLUMN planned_finish_at TIMESTAMP WITH TIME ZONE;

ALTER TABLE production_order
    ADD CONSTRAINT production_order_calculation_state_check CHECK (calculation_state IN
        ('NOT_CALCULATED', 'CALCULATING', 'UNKNOWN', 'LINKED')),
    ADD CONSTRAINT production_order_go_plan_id_key UNIQUE (go_plan_id),
    ADD CONSTRAINT production_order_go_plan_status_check CHECK (go_plan_status IN
        ('PROPOSED', 'ACCEPTED', 'REJECTED', 'CANCELLED')),
    ADD CONSTRAINT production_order_go_plan_link_check CHECK (
        (calculation_state = 'LINKED' AND go_plan_id IS NOT NULL AND go_plan_status IS NOT NULL)
        OR (calculation_state <> 'LINKED' AND go_plan_id IS NULL AND go_plan_status IS NULL));
