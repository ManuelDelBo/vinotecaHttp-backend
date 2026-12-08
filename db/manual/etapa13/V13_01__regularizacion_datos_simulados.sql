-- =====================================================================================================================
-- V13.4 - Regularizacion de datos historicos SIMULADOS. PROPUESTA: NO EJECUTAR SIN APROBACION.
-- Ejecutar con el cliente mysql SIN --force (se detiene en el primer error) y con el backend detenido.
-- No cambia: importes cobrados, totales, importes de pagos, fechas, stock, movimientos ni valores de costo.
-- No crea tablas ni cambia el esquema (solo tablas temporales). Rollback: V13_90. Requiere un backup completo previo.
-- Todo ocurre en una transaccion: si falla una guarda o un control, no queda nada aplicado.
-- =====================================================================================================================
SET NAMES utf8mb4;
SET SESSION sql_safe_updates = 0;

-- ---------------------------------------------------------------- 1. Guarda: los datos siguen como en la auditoria
CREATE TEMPORARY TABLE reg_guard (ok TINYINT NOT NULL CHECK (ok = 1));

CREATE TEMPORARY TABLE reg_lines AS
SELECT i.id
  FROM order_items i
  JOIN orders o ON o.id = i.order_id AND o.status = 'PAID'
  JOIN payments p ON p.order_id = o.id AND p.status = 'APPROVED';

INSERT INTO reg_guard SELECT COUNT(*) = 21 AND SUM(i.subtotal) = 1066100.00
    AND SUM(i.unit_cost IS NULL) = 20 AND SUM(i.price_source IS NULL) = 16 AND SUM(i.snapshot_recorded_at IS NOT NULL) = 0
  FROM order_items i WHERE i.id IN (SELECT id FROM reg_lines);

-- Cada pedido vendido cuadra: lineas = total = pago aprobado.
INSERT INTO reg_guard SELECT COUNT(*) = 0 FROM (
    SELECT o.id FROM orders o
      JOIN payments p ON p.order_id = o.id AND p.status = 'APPROVED'
      JOIN order_items i ON i.order_id = o.id
     WHERE o.status = 'PAID'
     GROUP BY o.id, o.total, p.amount
    HAVING SUM(i.subtotal) <> o.total OR o.total <> p.amount) x;

-- Las 15 ventas ya tienen fecha de aprobacion = creacion del pago (no hay que escribir fechas).
INSERT INTO reg_guard SELECT COUNT(*) = 15 AND SUM(p.approved_at <=> p.created_at) = 15
  FROM payments p JOIN orders o ON o.id = p.order_id WHERE p.status = 'APPROVED' AND o.status = 'PAID';

-- Los precios usados para reconstruir el desglose siguen siendo los mismos (14 minoristas y 2 mayoristas).
INSERT INTO reg_guard SELECT SUM(i.unit_price = v.price) = 14
    AND SUM(i.unit_price <> v.price AND i.unit_price = v.wholesale_price AND i.quantity >= v.wholesale_min_qty) = 2
  FROM order_items i JOIN product_variants v ON v.id = i.product_variant_id
 WHERE i.id IN (SELECT id FROM reg_lines) AND i.price_source IS NULL;

INSERT INTO reg_guard SELECT COUNT(*) = 38 AND SUM(cost_source = 'ESTIMATED_INITIAL_COST') = 35
    AND SUM(initial_cost_source = 'ESTIMATED_INITIAL_COST') = 37 FROM product_variants;

INSERT INTO reg_guard SELECT COUNT(*) = 15 FROM payments p JOIN orders o ON o.id = p.order_id
 WHERE p.status = 'APPROVED' AND o.status = 'PAID' AND p.approved_at_source = 'RECOVERED_FROM_CREATED_AT';

-- ---------------------------------------------------------------- 2. Fotos temporales para controlar lo que no debe cambiar
CREATE TEMPORARY TABLE reg_orders AS
SELECT o.id FROM orders o JOIN payments p ON p.order_id = o.id AND p.status = 'APPROVED'
 WHERE o.status = 'PAID' AND o.items_original_total IS NULL;
CREATE TEMPORARY TABLE reg_before_variants AS SELECT id, stock, price, initial_cost, average_cost FROM product_variants;
CREATE TEMPORARY TABLE reg_before_orders AS SELECT id, status, total, created_at FROM orders;
CREATE TEMPORARY TABLE reg_before_payments AS SELECT id, status, amount, created_at, approved_at FROM payments;
CREATE TEMPORARY TABLE reg_before_movements AS SELECT COUNT(*) AS n FROM stock_movements;

START TRANSACTION;

-- ---------------------------------------------------------------- 3. Origen de los costos (solo la etiqueta)
UPDATE product_variants
   SET cost_source = IF(cost_source = 'ESTIMATED_INITIAL_COST', 'DECLARED', cost_source),
       initial_cost_source = IF(initial_cost_source = 'ESTIMATED_INITIAL_COST', 'DECLARED', initial_cost_source)
 WHERE initial_cost_source = 'ESTIMATED_INITIAL_COST' OR cost_source = 'ESTIMATED_INITIAL_COST';

UPDATE inventory_snapshots SET cost_source = 'DECLARED' WHERE cost_source = 'ESTIMATED_INITIAL_COST';

-- ---------------------------------------------------------------- 4. Costo historico de las lineas vendidas
-- Sin costo: costo promedio actual de la variante. Con costo: se conserva el valor y solo cambia el origen.
UPDATE order_items i JOIN product_variants v ON v.id = i.product_variant_id
   SET i.unit_cost = v.average_cost, i.unit_cost_source = v.cost_source
 WHERE i.id IN (SELECT id FROM reg_lines) AND i.unit_cost IS NULL;

UPDATE order_items SET unit_cost_source = 'DECLARED'
 WHERE id IN (SELECT id FROM reg_lines) AND unit_cost_source = 'ESTIMATED_INITIAL_COST';

-- ---------------------------------------------------------------- 5. Desglose de precio (16 lineas)
-- El precio cobrado coincide con el minorista, o con el mayorista habiendo alcanzado el minimo. No habia promociones:
-- todas se crearon despues de estas ventas.
UPDATE order_items i JOIN product_variants v ON v.id = i.product_variant_id
   SET i.original_unit_price = v.price,
       i.discount_amount = v.price * i.quantity - i.subtotal,
       i.price_source = IF(i.unit_price = v.price, 'RETAIL', 'WHOLESALE')
 WHERE i.id IN (SELECT id FROM reg_lines) AND i.price_source IS NULL
   AND (i.unit_price = v.price OR (i.unit_price = v.wholesale_price AND i.quantity >= v.wholesale_min_qty));

-- Encabezado de los pedidos sin desglose (el total cobrado no se toca).
UPDATE orders o
  JOIN (SELECT order_id, SUM(original_unit_price * quantity) AS original, SUM(discount_amount) AS discount
          FROM order_items GROUP BY order_id) t ON t.order_id = o.id
   SET o.items_original_total = t.original, o.promotions_discount_total = t.discount
 WHERE o.id IN (SELECT id FROM reg_orders);

-- ---------------------------------------------------------------- 6. Datos del catalogo en las lineas
-- El nombre del producto pasa a ser el actual del catalogo en las 21 lineas; el atributo guardado al vender se conserva.
UPDATE order_items i
  JOIN product_variants v ON v.id = i.product_variant_id
  JOIN products p ON p.id = v.product_id
  JOIN categories c ON c.id = p.category_id
  JOIN brands b ON b.id = p.brand_id
  JOIN suppliers s ON s.id = p.supplier_id
   SET i.product_id_snapshot = p.id,
       i.product_name_snapshot = p.name,
       i.variant_attribute_snapshot = COALESCE(i.variant_attribute_snapshot, v.attribute),
       i.category_id_snapshot = c.id, i.category_name_snapshot = c.name,
       i.brand_id_snapshot = b.id, i.brand_name_snapshot = b.name,
       i.supplier_id_snapshot = s.id, i.supplier_name_snapshot = s.name,
       i.snapshot_recorded_at = UTC_TIMESTAMP(6) - INTERVAL 3 HOUR
 WHERE i.id IN (SELECT id FROM reg_lines);

-- Campania: solo ventas con una promocion de campania hechas dentro de la vigencia de esa campania.
UPDATE order_items i
  JOIN orders o ON o.id = i.order_id
  JOIN promotions pm ON pm.id = i.promotion_id
  JOIN campaigns c ON c.id = pm.campaign_id
   SET i.campaign_id_snapshot = c.id, i.campaign_name_snapshot = c.name
 WHERE i.id IN (SELECT id FROM reg_lines) AND o.created_at BETWEEN c.start_at AND c.end_at;

-- ---------------------------------------------------------------- 7. Fechas
-- La fecha no cambia (creacion del pago). Se da por valida para las estadisticas por ser datos de prueba.
UPDATE payments p JOIN orders o ON o.id = p.order_id
   SET p.approved_at_source = 'RECORDED'
 WHERE p.status = 'APPROVED' AND o.status = 'PAID' AND p.approved_at_source = 'RECOVERED_FROM_CREATED_AT';

-- ---------------------------------------------------------------- 8. Controles antes de confirmar
INSERT INTO reg_guard SELECT COUNT(*) = 0 FROM order_items i
  JOIN product_variants v ON v.id = i.product_variant_id JOIN products p ON p.id = v.product_id
 WHERE i.id IN (SELECT id FROM reg_lines) AND NOT (i.product_name_snapshot <=> p.name);

INSERT INTO reg_guard SELECT COUNT(*) = 21 AND SUM(subtotal) = 1066100.00 AND SUM(discount_amount) = 110400.00
    AND SUM(unit_cost IS NULL) = 0 AND SUM(price_source IS NULL) = 0
    AND SUM(category_id_snapshot IS NULL OR brand_id_snapshot IS NULL OR supplier_id_snapshot IS NULL
            OR product_name_snapshot IS NULL) = 0
    AND SUM(original_unit_price * quantity - discount_amount <> subtotal) = 0
  FROM order_items WHERE id IN (SELECT id FROM reg_lines);

INSERT INTO reg_guard SELECT COUNT(*) = 0 FROM product_variants v JOIN reg_before_variants b ON b.id = v.id
 WHERE v.stock <> b.stock OR v.price <> b.price
    OR NOT (v.average_cost <=> b.average_cost) OR NOT (v.initial_cost <=> b.initial_cost);

INSERT INTO reg_guard SELECT COUNT(*) = 0 FROM orders o JOIN reg_before_orders b ON b.id = o.id
 WHERE NOT (o.status <=> b.status) OR o.total <> b.total OR o.created_at <> b.created_at;

INSERT INTO reg_guard SELECT COUNT(*) = 0 FROM payments p JOIN reg_before_payments b ON b.id = p.id
 WHERE p.status <> b.status OR p.amount <> b.amount OR p.created_at <> b.created_at OR NOT (p.approved_at <=> b.approved_at);

INSERT INTO reg_guard SELECT (SELECT COUNT(*) FROM stock_movements) = n FROM reg_before_movements;

COMMIT;

SELECT 'Regularizacion aplicada' AS resultado;
