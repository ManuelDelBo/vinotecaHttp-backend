-- Etapa 20 - Mercado Pago Checkout Pro (Orders API)
-- Tipo: SOLO LECTURA. Cualquier 'BLOQUEO' detiene la migracion.

SELECT 'V19 aplicada' AS control, IF(COUNT(*) > 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND INDEX_NAME = 'uk_notifications_event';

SELECT 'V20 sin aplicar' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('mp_orders', 'mp_transactions', 'mp_adjustments', 'mp_webhook_events');

SELECT 'tipos de notificacion esperados' AS control,
       IF(COLUMN_TYPE = "enum('NEW_PROMOTION','ORDER_CANCELLED','ORDER_COMPLETED','ORDER_CONFIRMED','ORDER_CREATED','ORDER_PREPARING','PASSWORD_CHANGED','USER_REGISTRATION','ORDER_EXPIRED','TRANSFER_DECLARED','PAYMENT_APPROVED','PAYMENT_REJECTED','PURCHASE_CONFIRMED')", 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'type';

SELECT 'payments.id es bigint' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME = 'id' AND COLUMN_TYPE = 'bigint';

SELECT (SELECT COUNT(*) FROM payments) AS pagos, (SELECT COUNT(*) FROM notifications) AS notificaciones;
