-- ============================================================================
-- Etapa 15 - Archivo : V15_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. 'FALTANTE' = problema. Comparar los totales de pagos con los de la prevalidacion.
-- ============================================================================

SELECT '1. tabla transfer_settings' AS control, IF(COUNT(*) = 8, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'transfer_settings';

SELECT '2. columnas en payments' AS control, IF(COUNT(*) = 4, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME LIKE 'transfer\_%' AND IS_NULLABLE = 'YES';

SELECT '3. filas de configuracion' AS control, COUNT(*) AS cantidad FROM transfer_settings;

SELECT status, payment_method, COUNT(*) AS pagos, SUM(amount) AS importe
  FROM payments GROUP BY status, payment_method ORDER BY status, payment_method;
