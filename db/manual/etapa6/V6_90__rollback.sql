-- ============================================================================
-- Etapa 6 - Historial de precios y descuentos en los pedidos
-- Archivo : V6_90__rollback.sql
-- Tipo    : DDL de reversa. NO ejecutar salvo que haga falta volver atras.
--
-- Descarta los CHECK y las 8 columnas nuevas. Los importes que ya existian (unit_price, subtotal, total) y todos los
-- pedidos quedan como estan; solo se pierde el desglose (precio de lista, descuento, origen y promocion) de los
-- pedidos creados despues de V6_01.
--
-- Orden: si se aplico la V7 (clave foranea order_items.promotion_id -> promotions), revertirla ANTES.
-- Antes de revertir, desplegar la version de la aplicacion SIN esta funcion: la actual no arranca sin las columnas
-- (ddl-auto=validate).
-- ============================================================================

ALTER TABLE order_items DROP CHECK chk_order_items_price_breakdown;
ALTER TABLE orders      DROP CHECK chk_orders_discount_breakdown;

ALTER TABLE order_items
    DROP COLUMN promotion_detail_snapshot,
    DROP COLUMN promotion_name_snapshot,
    DROP COLUMN promotion_id,
    DROP COLUMN price_source,
    DROP COLUMN discount_amount,
    DROP COLUMN original_unit_price;

ALTER TABLE orders
    DROP COLUMN promotions_discount_total,
    DROP COLUMN items_original_total;
