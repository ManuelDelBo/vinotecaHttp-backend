-- ============================================================================
-- Etapa 6 - Historial de precios y descuentos en los pedidos
-- Archivo : V6_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. Se puede ejecutar en cualquier momento, tambien con pedidos nuevos.
--
-- Cualquier fila con estado 'FALTANTE' o 'ERROR' indica un problema. Las filas "informativo" no son controles.
-- ============================================================================

-- ---------------------------------------------------------------- estructura

SELECT 'columnas nuevas de order_items (6, nulables)' AS control,
       IF(COUNT(*) = 6, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND IS_NULLABLE = 'YES'
   AND COLUMN_NAME IN ('original_unit_price', 'discount_amount', 'price_source', 'promotion_id',
                       'promotion_name_snapshot', 'promotion_detail_snapshot');

SELECT 'columnas nuevas de orders (2, nulables)' AS control,
       IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND IS_NULLABLE = 'YES'
   AND COLUMN_NAME IN ('items_original_total', 'promotions_discount_total');

SELECT 'tipos: importes DECIMAL(19,2), origen VARCHAR(16)' AS control,
       IF(SUM(
              (COLUMN_NAME IN ('original_unit_price', 'discount_amount', 'items_original_total', 'promotions_discount_total')
               AND COLUMN_TYPE = 'decimal(19,2)')
           OR (COLUMN_NAME = 'price_source' AND COLUMN_TYPE = 'varchar(16)')
           OR (COLUMN_NAME = 'promotion_id' AND COLUMN_TYPE = 'bigint')
           OR (COLUMN_NAME = 'promotion_name_snapshot' AND COLUMN_TYPE = 'varchar(255)')
           OR (COLUMN_NAME = 'promotion_detail_snapshot' AND COLUMN_TYPE = 'varchar(100)')) = 8, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND ((TABLE_NAME = 'order_items' AND COLUMN_NAME IN ('original_unit_price', 'discount_amount', 'price_source',
                                                        'promotion_id', 'promotion_name_snapshot', 'promotion_detail_snapshot'))
     OR (TABLE_NAME = 'orders' AND COLUMN_NAME IN ('items_original_total', 'promotions_discount_total')));

SELECT 'CHECK chk_order_items_price_breakdown' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items'
   AND CONSTRAINT_NAME = 'chk_order_items_price_breakdown' AND CONSTRAINT_TYPE = 'CHECK';

SELECT 'CHECK chk_orders_discount_breakdown' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'orders'
   AND CONSTRAINT_NAME = 'chk_orders_discount_breakdown' AND CONSTRAINT_TYPE = 'CHECK';

-- ---------------------------------------------------------------- coherencia de los datos

-- El importe del pedido es la suma de sus lineas (vale para historicos y nuevos).
SELECT 'pedidos cuyo total no es la suma de sus items' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM orders o
 WHERE o.total <> (SELECT COALESCE(SUM(i.subtotal), 0) FROM order_items i WHERE i.order_id = o.id);

-- Historicos (sin desglose): hoy cumplen subtotal = unit_price x cantidad. Es una comprobacion de compatibilidad.
SELECT 'items historicos con subtotal distinto de unit_price x cantidad' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM order_items
 WHERE original_unit_price IS NULL AND subtotal <> unit_price * quantity;

-- Un item sin desglose no puede tener datos de promocion sueltos (promotion_id no entra en el CHECK).
SELECT 'items con promotion_id pero sin origen PROMOTION' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM order_items
 WHERE promotion_id IS NOT NULL AND (price_source IS NULL OR price_source <> 'PROMOTION');

-- Lo que el CHECK de orders no puede ver: el resumen del pedido debe coincidir con sus lineas.
SELECT 'pedidos con desglose cuyo items_original_total no es la suma de sus lineas' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM orders o
 WHERE o.items_original_total IS NOT NULL
   AND o.items_original_total <> (SELECT COALESCE(SUM(i.original_unit_price * i.quantity), 0)
                                    FROM order_items i WHERE i.order_id = o.id);

SELECT 'pedidos con desglose que tienen lineas sin desglose (o al reves)' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM orders o
 WHERE (o.items_original_total IS NOT NULL
        AND EXISTS (SELECT 1 FROM order_items i WHERE i.order_id = o.id AND i.original_unit_price IS NULL))
    OR (o.items_original_total IS NULL
        AND EXISTS (SELECT 1 FROM order_items i WHERE i.order_id = o.id AND i.original_unit_price IS NOT NULL));

SELECT 'pedidos con descuentos distintos de la suma de los descuentos de sus lineas' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM orders o
 WHERE o.promotions_discount_total IS NOT NULL
   AND o.promotions_discount_total <> (SELECT COALESCE(SUM(i.discount_amount), 0)
                                         FROM order_items i WHERE i.order_id = o.id);

-- ---------------------------------------------------------------- informativo (no son controles)

SELECT COUNT(*)                                   AS pedidos,
       SUM(items_original_total IS NULL)          AS pedidos_historicos_sin_desglose,
       SUM(items_original_total IS NOT NULL)      AS pedidos_con_desglose
  FROM orders;

SELECT COUNT(*)                                   AS items,
       SUM(original_unit_price IS NULL)           AS items_historicos_sin_desglose,
       SUM(original_unit_price IS NOT NULL)       AS items_con_desglose
  FROM order_items;
