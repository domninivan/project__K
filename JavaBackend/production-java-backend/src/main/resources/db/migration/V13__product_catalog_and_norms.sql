ALTER TABLE product
    ADD COLUMN article VARCHAR(64),
    ADD COLUMN unit VARCHAR(10) NOT NULL DEFAULT 'PCS',
    ADD COLUMN material VARCHAR(200),
    ADD COLUMN length_mm NUMERIC(12,3),
    ADD COLUMN width_mm NUMERIC(12,3),
    ADD COLUMN height_mm NUMERIC(12,3),
    ADD COLUMN diameter_mm NUMERIC(12,3),
    ADD COLUMN image_url VARCHAR(1000),
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
UPDATE product SET article = 'PRD-' || id;
ALTER TABLE product
    ALTER COLUMN article SET NOT NULL,
    ALTER COLUMN description TYPE VARCHAR(4000),
    ADD CONSTRAINT product_article_unique UNIQUE (article),
    ADD CONSTRAINT product_article_nonblank CHECK (btrim(article) <> ''),
    ADD CONSTRAINT product_unit_check CHECK (unit = 'PCS'),
    ADD CONSTRAINT product_dimensions_check CHECK (
        (length_mm IS NULL OR length_mm > 0) AND (width_mm IS NULL OR width_mm > 0)
        AND (height_mm IS NULL OR height_mm > 0) AND (diameter_mm IS NULL OR diameter_mm > 0)),
    ADD CONSTRAINT product_version_check CHECK (version >= 0);
-- Route replacement can swap sequence numbers while preserving operation IDs.
-- The service defers this constraint only inside the atomic replacement transaction.
ALTER TABLE product_operation DROP CONSTRAINT uq_product_operation_sequence;
ALTER TABLE product_operation ADD CONSTRAINT uq_product_operation_sequence
    UNIQUE (product_id, sequence_number) DEFERRABLE INITIALLY IMMEDIATE;
-- order_item_operation is deliberately unchanged: captured routes are immutable.
