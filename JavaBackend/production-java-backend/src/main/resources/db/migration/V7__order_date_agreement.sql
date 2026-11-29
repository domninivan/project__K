ALTER TABLE production_order
    ADD COLUMN proposal_plan_id INTEGER,
    ADD COLUMN proposed_date DATE,
    ADD COLUMN proposal_status VARCHAR(16) NOT NULL DEFAULT 'NONE',
    ADD COLUMN proposal_comment VARCHAR(500),
    ADD COLUMN client_response VARCHAR(500),
    ADD COLUMN proposed_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN responded_at TIMESTAMP WITH TIME ZONE,
    ADD COLUMN agreed_date DATE,
    ADD CONSTRAINT production_order_proposal_status_check CHECK (
        proposal_status IN ('NONE', 'PENDING', 'ACCEPTED', 'REJECTED')),
    ADD CONSTRAINT production_order_proposal_plan_id_check CHECK (proposal_plan_id > 0),
    ADD CONSTRAINT production_order_proposal_data_check CHECK (
        (proposal_status = 'NONE' AND proposal_plan_id IS NULL AND proposed_date IS NULL
            AND proposed_at IS NULL AND proposal_comment IS NULL AND client_response IS NULL AND responded_at IS NULL)
        OR (proposal_status <> 'NONE' AND proposal_plan_id IS NOT NULL AND proposed_date IS NOT NULL
            AND proposed_at IS NOT NULL AND (
                (proposal_status = 'PENDING' AND responded_at IS NULL AND client_response IS NULL)
                OR (proposal_status = 'ACCEPTED' AND responded_at IS NOT NULL
                    AND agreed_date IS NOT NULL AND agreed_date = proposed_date)
                OR (proposal_status = 'REJECTED' AND responded_at IS NOT NULL))));
