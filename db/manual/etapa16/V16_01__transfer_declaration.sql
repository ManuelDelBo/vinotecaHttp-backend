-- ============================================================================
-- Etapa 16 - Aviso y baja de transferencias
-- Archivo : V16_01__transfer_declaration.sql
-- Tipo    : Dos columnas NULL en payments. No modifica filas. Ejecutar una sola vez: si ya existen, falla.
-- ============================================================================

ALTER TABLE payments
    ADD COLUMN transfer_declared_at  DATETIME(6) NULL,
    ADD COLUMN transfer_cancelled_at DATETIME(6) NULL;
