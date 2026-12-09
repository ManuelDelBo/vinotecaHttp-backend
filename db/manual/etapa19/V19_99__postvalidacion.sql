-- Etapa 19 - Postvalidacion (solo lectura).
SELECT 'columna event_seq' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'event_seq';

SELECT 'mensaje de 600' AS control, IF(CHARACTER_MAXIMUM_LENGTH = 600, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'message';

SELECT 'tipos nuevos' AS control, IF(COLUMN_TYPE LIKE '%%PURCHASE_CONFIRMED%%', 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'type';

SELECT 'clave unica ampliada' AS control, IF(COUNT(*) = 4, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND INDEX_NAME = 'uk_notifications_event';

SELECT COUNT(*) AS notificaciones FROM notifications;
