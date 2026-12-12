-- Etapa 19 - Prevalidacion (solo lectura). Si algo dice BLOQUEO, no seguir.
SELECT 'V17 y V18 aplicadas' AS control, IF(COUNT(DISTINCT INDEX_NAME) = 2, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND INDEX_NAME IN ('uk_notifications_user_type_order', 'uk_payment_reviews_cancellation');

SELECT 'V19 sin aplicar' AS control, IF(COUNT(*) = 0, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'event_seq';

SELECT 'tipos actuales esperados' AS control, IF(COLUMN_TYPE = "enum('NEW_PROMOTION','ORDER_CANCELLED','ORDER_COMPLETED','ORDER_CONFIRMED','ORDER_CREATED','ORDER_PREPARING','PASSWORD_CHANGED','USER_REGISTRATION')", 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'type';

SELECT COUNT(*) AS notificaciones FROM notifications;
