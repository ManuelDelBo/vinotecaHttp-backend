-- ============================================================================
-- Etapa 16 - Aviso y baja de transferencias
-- Archivo : V16_00__prevalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier 'BLOQUEO' detiene la migracion.
-- ============================================================================

SELECT 'V15 aplicada' AS control, IF(COUNT(*) = 4, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments'
   AND COLUMN_NAME IN ('transfer_holder', 'transfer_bank', 'transfer_cbu', 'transfer_alias');

SELECT 'columnas nuevas ausentes' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments'
   AND COLUMN_NAME IN ('transfer_declared_at', 'transfer_cancelled_at');

-- Informativo: para comparar despues.
SELECT status, payment_method, COUNT(*) AS pagos, SUM(amount) AS importe
  FROM payments GROUP BY status, payment_method ORDER BY status, payment_method;
