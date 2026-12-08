-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_02__movement_costs.sql
-- Tipo    : DDL aditivo sobre stock_movements. Los movimientos existentes quedan en NULL: no se inventan costos ni compras.
-- ============================================================================

ALTER TABLE stock_movements
    ADD COLUMN unit_cost          DECIMAL(19,4) NULL,
    ADD COLUMN average_cost_after DECIMAL(19,4) NULL,
    ADD COLUMN supplier_id        BIGINT        NULL,
    ADD COLUMN received_on        DATE          NULL,
    ADD CONSTRAINT chk_movements_unit_cost CHECK (unit_cost >= 0),
    ADD CONSTRAINT chk_movements_average_cost CHECK (average_cost_after >= 0),
    -- Una recepcion de compra (con fecha de ingreso) siempre tiene costo
    ADD CONSTRAINT chk_movements_receipt CHECK (received_on IS NULL OR unit_cost IS NOT NULL),
    ADD CONSTRAINT fk_stock_movements_supplier FOREIGN KEY (supplier_id) REFERENCES suppliers (id);
