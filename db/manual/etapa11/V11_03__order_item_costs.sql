-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_03__order_item_costs.sql
-- Tipo    : DDL aditivo sobre order_items (costo historico). Las ventas anteriores quedan en NULL.
-- ============================================================================

ALTER TABLE order_items
    ADD COLUMN unit_cost        DECIMAL(19,4) NULL,
    ADD COLUMN unit_cost_source VARCHAR(32)   NULL,
    ADD CONSTRAINT chk_order_items_unit_cost CHECK (unit_cost >= 0),
    ADD CONSTRAINT chk_order_items_cost_source CHECK ((unit_cost IS NULL) = (unit_cost_source IS NULL));
