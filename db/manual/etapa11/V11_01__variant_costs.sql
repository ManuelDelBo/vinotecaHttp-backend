-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_01__variant_costs.sql
-- Tipo    : DDL aditivo sobre product_variants. No cambia datos previos; los costos los carga la V11_05.
--           initial_cost_eligible = 1 solo en las filas que ya existian; las nuevas nacen en 0.
-- ============================================================================

ALTER TABLE product_variants
    ADD COLUMN initial_cost                DECIMAL(19,4) NULL,
    ADD COLUMN initial_cost_source         VARCHAR(32)   NULL,
    ADD COLUMN average_cost                DECIMAL(19,4) NULL,
    ADD COLUMN cost_source                 VARCHAR(32)   NULL,
    ADD COLUMN cost_initialized_at         DATETIME(6)   NULL,
    ADD COLUMN cost_initialized_by_user_id BIGINT        NULL,
    ADD COLUMN initial_cost_eligible       BIT(1)        NOT NULL DEFAULT b'1',
    ADD CONSTRAINT chk_variants_initial_cost CHECK (initial_cost >= 0),
    ADD CONSTRAINT chk_variants_initial_source CHECK ((initial_cost IS NULL) = (initial_cost_source IS NULL)),
    ADD CONSTRAINT chk_variants_initial_source_value CHECK (initial_cost_source IN ('ESTIMATED_INITIAL_COST', 'DECLARED')),
    ADD CONSTRAINT chk_variants_average_cost CHECK (average_cost >= 0),
    -- Costo y origen: los dos o ninguno
    ADD CONSTRAINT chk_variants_cost_source CHECK ((average_cost IS NULL) = (cost_source IS NULL)),
    ADD CONSTRAINT chk_variants_cost_source_value CHECK (cost_source IN ('ESTIMATED_INITIAL_COST', 'DECLARED', 'PURCHASE', 'MIXED'));

ALTER TABLE product_variants ALTER COLUMN initial_cost_eligible SET DEFAULT b'0';
