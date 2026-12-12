-- ============================================================================
-- Etapa 17 - Confirmacion manual de transferencias y avisos internos
-- Archivo : V17_00__prevalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier 'BLOQUEO' detiene la migracion.
-- ============================================================================

SELECT 'V16 aplicada' AS control, IF(COUNT(*) = 2, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments'
   AND COLUMN_NAME IN ('transfer_declared_at', 'transfer_cancelled_at');

SELECT 'payment_reviews ausente' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews';

SELECT 'notifications.order_id ausente' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'order_id';

SELECT 'tipo ORDER_CONFIRMED disponible' AS control,
       IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'type'
   AND COLUMN_TYPE LIKE '%ORDER_CONFIRMED%';

SELECT 'ids bigint en orders y payments' AS control, IF(COUNT(*) = 2, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('orders', 'payments') AND COLUMN_NAME = 'id' AND DATA_TYPE = 'bigint';

-- Informativo: para comparar despues.
SELECT (SELECT COUNT(*) FROM notifications) AS notificaciones, (SELECT COUNT(*) FROM payments) AS pagos,
       (SELECT COUNT(*) FROM orders) AS pedidos;
