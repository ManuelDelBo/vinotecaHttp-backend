-- Etapa 20 - Mercado Pago Checkout Pro (Orders API)
-- Tipo: SOLO LECTURA. 'FALTANTE' = problema.

SELECT 'cuatro tablas' AS control, IF(COUNT(*) = 4, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('mp_orders', 'mp_transactions', 'mp_adjustments', 'mp_webhook_events');

SELECT 'claves unicas' AS control, IF(COUNT(DISTINCT INDEX_NAME) = 5, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND NON_UNIQUE = 0 AND INDEX_NAME IN
       ('uk_mp_orders_external_id', 'uk_mp_orders_mp_order', 'uk_mp_orders_active', 'uk_mp_transactions_mp_payment',
        'uk_mp_adjustments_mp');

SELECT 'claves foraneas' AS control, IF(COUNT(*) = 4, 'OK', 'FALTANTE') AS estado
  FROM information_schema.REFERENTIAL_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME IN ('mp_orders', 'mp_transactions', 'mp_adjustments', 'mp_webhook_events');

SELECT 'tipo PAYMENT_ALERT' AS control, IF(COLUMN_TYPE LIKE '%''PAYMENT_ALERT''%', 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'notifications' AND COLUMN_NAME = 'type';

SELECT (SELECT COUNT(*) FROM mp_orders) AS orders_mp, (SELECT COUNT(*) FROM payments) AS pagos,
       (SELECT COUNT(*) FROM notifications) AS notificaciones;
