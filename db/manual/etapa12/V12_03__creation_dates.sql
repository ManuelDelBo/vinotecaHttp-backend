-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_03__creation_dates.sql
-- Tipo    : DDL aditivo: fecha de alta de productos y variantes (NULL = desconocida).
-- ============================================================================

ALTER TABLE products ADD COLUMN created_at DATETIME(6) NULL;
ALTER TABLE product_variants ADD COLUMN created_at DATETIME(6) NULL;
