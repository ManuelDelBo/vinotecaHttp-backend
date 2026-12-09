-- ============================================================================
-- Etapa 15 - Datos de cobro por transferencia
-- Archivo : V15_00__prevalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier 'BLOQUEO' detiene la migracion.
-- ============================================================================

SELECT 'transfer_settings no existe' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'transfer_settings';

SELECT 'payments sin columnas transfer_*' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME LIKE 'transfer\_%';

-- Informativo: para comparar despues. Un pago por transferencia anterior queda sin copia de la cuenta.
SELECT status, payment_method, COUNT(*) AS pagos, SUM(amount) AS importe
  FROM payments GROUP BY status, payment_method ORDER BY status, payment_method;
