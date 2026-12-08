-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_07__historical_data.sql
-- Tipo    : Unica escritura sobre datos previos, solo en columnas nuevas. Se puede repetir sin cambiar nada.
-- ============================================================================

SET NAMES utf8mb4;

-- Pagos aprobados antes de la V12: fecha de referencia RECUPERADA de created_at (no se registro originalmente).
UPDATE payments
   SET approved_at = created_at, approved_at_source = 'RECOVERED_FROM_CREATED_AT'
 WHERE status = 'APPROVED' AND approved_at IS NULL;

-- Variantes: la unica fuente confiable del alta es la carga del costo declarado, que solo ocurre al crearlas.
-- El resto de las variantes y todos los productos quedan con fecha desconocida.
UPDATE product_variants
   SET created_at = cost_initialized_at
 WHERE created_at IS NULL AND initial_cost_source = 'DECLARED' AND cost_initialized_at IS NOT NULL;
