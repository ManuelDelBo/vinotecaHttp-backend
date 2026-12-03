-- ============================================================================
-- Etapa 6 - Historial de precios y descuentos en los pedidos
-- Archivo : V6_98__prueba_check_transaccional.sql
-- Tipo    : PRUEBA con escrituras que SIEMPRE se revierten (UPDATE dentro de una transaccion + ROLLBACK).
--           Opcional: V6_99 ya confirma que los CHECK existen; esto demuestra que ademas FUNCIONAN sobre la base real.
--
-- Solo usa UPDATE sobre filas existentes (nunca INSERT: un INSERT revertido igual consumiria numeros de AUTO_INCREMENT).
-- Se ejecuta con --force: las pruebas marcadas "RECHAZO" tienen que fallar con
--   ERROR 3819 (HY000): Check constraint '...' is violated.
-- y las marcadas "ACEPTACION" no deben dar ningun error. Al final, ROLLBACK: ninguna fila queda modificada (se comprueba
-- volviendo a ejecutar V6_00 y comparando las huellas).
-- ============================================================================

START TRANSACTION;

SET @item  := (SELECT MIN(id) FROM order_items);
SET @orden := (SELECT order_id FROM order_items WHERE id = @item);

SELECT 'ACEPTACION 1: desglose minorista coherente en un item existente' AS prueba;
UPDATE order_items
   SET original_unit_price = unit_price, discount_amount = 0, price_source = 'RETAIL'
 WHERE id = @item;

SELECT 'RECHAZO 2: descuento que no cierra con el subtotal' AS prueba;
UPDATE order_items SET discount_amount = 1 WHERE id = @item;

SELECT 'RECHAZO 3: desglose parcial (solo el precio original)' AS prueba;
UPDATE order_items
   SET original_unit_price = unit_price, discount_amount = NULL, price_source = NULL
 WHERE id = @item;

SELECT 'RECHAZO 4: origen invalido' AS prueba;
UPDATE order_items SET price_source = 'COUPON' WHERE id = @item;

SELECT 'RECHAZO 5: origen PROMOTION sin nombre ni detalle' AS prueba;
UPDATE order_items SET price_source = 'PROMOTION' WHERE id = @item;

SELECT 'ACEPTACION 6: pedido con desglose coherente (total + descuento = lista)' AS prueba;
UPDATE orders SET items_original_total = total + 100.00, promotions_discount_total = 100.00 WHERE id = @orden;

SELECT 'RECHAZO 7: pedido con desglose incoherente' AS prueba;
UPDATE orders SET items_original_total = total + 99.00 WHERE id = @orden;

SELECT 'RECHAZO 8: pedido con una sola de las dos columnas' AS prueba;
UPDATE orders SET promotions_discount_total = NULL WHERE id = @orden;

ROLLBACK;

SELECT 'ROLLBACK ejecutado: ninguna fila quedo modificada' AS resultado;
