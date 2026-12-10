-- ============================================================================
-- Etapa 14 - Permiso para confirmar pagos
-- Archivo : V14_00__prevalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier 'BLOQUEO' detiene la migracion.
-- ============================================================================

SELECT 'permit_entity.permit es un ENUM' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit' AND COLUMN_TYPE LIKE 'enum(%';

-- Informativo: no se modifican. Un pago pendiente sobre un pedido que ya no esta pendiente se revisa a mano.
SELECT 'pagos PENDING sobre pedidos cerrados' AS control, COUNT(*) AS cantidad
  FROM payments p JOIN orders o ON o.id = p.order_id
 WHERE p.status = 'PENDING' AND o.status <> 'PENDING_PAYMENT';

SELECT status, payment_method, COUNT(*) AS pagos, SUM(amount) AS importe
  FROM payments GROUP BY status, payment_method ORDER BY status, payment_method;
