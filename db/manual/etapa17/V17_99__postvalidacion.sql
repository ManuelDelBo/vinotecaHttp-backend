-- ============================================================================
-- Etapa 17 - Confirmacion manual de transferencias y avisos internos
-- Archivo : V17_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. 'FALTANTE' = problema. Comparar los totales con la prevalidacion.
-- ============================================================================

SELECT 'notifications.order_id' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'order_id';

SELECT 'clave unica de avisos' AS control, IF(COUNT(*) = 3, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND INDEX_NAME = 'uk_notifications_user_type_order';

SELECT 'payment_reviews' AS control, IF(COUNT(*) = 8, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews';

SELECT 'claves foraneas nuevas' AS control, IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.REFERENTIAL_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME IN ('fk_notifications_order', 'fk_payment_reviews_payment');

SELECT 'restricciones de revision' AS control, IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'payment_reviews' AND CONSTRAINT_TYPE = 'CHECK';

SELECT (SELECT COUNT(*) FROM notifications) AS notificaciones, (SELECT COUNT(*) FROM payments) AS pagos,
       (SELECT COUNT(*) FROM orders) AS pedidos;
