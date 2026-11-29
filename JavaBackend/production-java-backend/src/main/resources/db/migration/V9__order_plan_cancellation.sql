ALTER TABLE production_order
    ADD COLUMN cancellation_state VARCHAR(16) NOT NULL DEFAULT 'NONE',
    ADD CONSTRAINT production_order_cancellation_state_check CHECK (
        cancellation_state IN ('NONE', 'PENDING', 'COMPLETED')),
    ADD CONSTRAINT production_order_cancellation_result_check CHECK (
        cancellation_state <> 'COMPLETED' OR status = 'CANCELLED');
