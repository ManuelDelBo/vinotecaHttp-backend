-- ============================================================================
-- Etapa 16 - Aviso y baja de transferencias
-- Archivo : V16_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. 'FALTANTE' = problema. Comparar los totales con la prevalidacion.
-- ============================================================================

SELECT 'columnas nuevas' AS control, IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments'
   AND COLUMN_NAME IN ('transfer_declared_at', 'transfer_cancelled_at') AND IS_NULLABLE = 'YES';

SELECT status, payment_method, COUNT(*) AS pagos, SUM(amount) AS importe
  FROM payments GROUP BY status, payment_method ORDER BY status, payment_method;
