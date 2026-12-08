-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_01__payment_approval.sql
-- Tipo    : DDL aditivo sobre payments. No cambia estados ni importes.
-- ============================================================================

ALTER TABLE payments
    ADD COLUMN approved_at        DATETIME(6) NULL,
    ADD COLUMN approved_at_source VARCHAR(32) NULL,
    ADD CONSTRAINT chk_payments_approval_source CHECK ((approved_at IS NULL) = (approved_at_source IS NULL)),
    ADD CONSTRAINT chk_payments_approval_source_value
        CHECK (approved_at_source IN ('RECORDED', 'RECOVERED_FROM_CREATED_AT'));
