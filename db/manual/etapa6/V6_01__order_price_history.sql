-- ============================================================================
-- Etapa 6 - Historial de precios y descuentos en los pedidos
-- Archivo : V6_01__order_price_history.sql
-- Version : 1.0 (propuesta, NO ejecutada en la base de desarrollo)
-- Motor   : MySQL 8.0
-- Tipo    : DDL aditivo sobre order_items y orders. No modifica ninguna fila existente.
--
-- Requiere:
--   - Los scripts de db/manual/etapa2 a etapa5 ya aplicados.
--   - Backup logico completo verificado.
--   - Aplicarlo ANTES de desplegar la version de la aplicacion que lo usa: la aplicacion arranca con
--     ddl-auto=validate y no inicia si faltan estas columnas.
--
-- Para que sirve:
--   Cuando un pedido se confirma, se guarda como se formo el precio de cada linea: precio de lista, cantidad,
--   descuento aplicado, importe final de la linea y de donde sale el precio (minorista, mayorista o promocion,
--   con su nombre y tipo). Es un historial CONGELADO: editar, desactivar o borrar una promocion despues no cambia
--   ningun pedido.
--
-- Columnas nuevas en order_items (todas NULL):
--   original_unit_price        precio minorista de lista al confirmar el pedido.
--   discount_amount            descuento TOTAL de la linea (>= 0): lista x cantidad - importe final.
--   price_source               RETAIL | WHOLESALE | PROMOTION.
--   promotion_id               promocion aplicada. Columna simple: la clave foranea (ON DELETE SET NULL) la agrega
--                              la V7 junto con la tabla promotions. Queda FUERA de los CHECK (ver mas abajo).
--   promotion_name_snapshot    nombre de la promocion al confirmar (texto, no cambia si se renombra o se borra).
--   promotion_detail_snapshot  tipo/detalle legible: "2x1", "3x2", "20 %"...
--   (subtotal, que ya existe, es SIEMPRE el importe final y autoritativo de la linea.)
--
-- Columnas nuevas en orders (todas NULL):
--   items_original_total       suma de (precio de lista x cantidad) de todas las lineas.
--   promotions_discount_total  descuentos totales de las lineas (>= 0).
--   (total, que ya existe, sigue siendo el importe final a pagar: items_original_total - promotions_discount_total.)
--
-- Pedidos historicos (anteriores a esta migracion):
--   - NO se backfillean: las columnas nuevas quedan en NULL. NULL significa "pedido anterior al desglose": las
--     pantallas y el correo lo muestran como hasta ahora (cantidad, unit_price, subtotal y total guardados).
--   - Cumplen los CHECK por la rama "todo NULL".
--
-- unit_price (ya existente):
--   En pedidos NUEVOS es el precio unitario EFECTIVO (subtotal / cantidad, 2 decimales), solo referencial y por
--   compatibilidad. Con promociones X por Y puede diferir un centavo de subtotal / cantidad (3 unidades con 2x1 a
--   $10.000 = $20.000; 20.000 / 3 = 6.666,67 y 6.666,67 x 3 = 20.000,01). Por eso NINGUN CHECK ni calculo usa
--   unit_price: la coherencia se verifica con original_unit_price y discount_amount, y subtotal manda.
--
-- Garantias de coherencia (CHECK, aplicados a INSERT y UPDATE):
--   chk_order_items_price_breakdown
--     * desglose completo o ausente: o las 5 columnas (sin promotion_id) estan en NULL, o estan todas completas;
--     * con desglose: original_unit_price >= 0, discount_amount >= 0, subtotal >= 0, origen valido y
--       original_unit_price x quantity - discount_amount = subtotal (exacto, en decimal);
--     * origen PROMOTION => nombre y detalle obligatorios; RETAIL/WHOLESALE => sin nombre ni detalle.
--   chk_orders_discount_breakdown
--     * las 2 columnas del pedido, ambas NULL o ambas completas;
--     * con desglose: promotions_discount_total >= 0 e items_original_total - promotions_discount_total = total.
--   Lo que un CHECK no puede validar (MySQL no permite consultar otras tablas): que items_original_total sea la suma
--   de las lineas. Lo garantiza la aplicacion al crear el pedido y lo verifica V6_99.
--
-- Restricciones de MySQL tenidas en cuenta:
--   - Un CHECK no puede usar columnas con clave foranea ON DELETE/ON UPDATE (SET NULL, CASCADE): por eso
--     promotion_id no participa de ningun CHECK.
--   - Un CHECK cuyo resultado es NULL se considera cumplido: todas las condiciones del desglose completo exigen
--     IS NOT NULL de forma explicita para que un NULL no las deje pasar.
--   - Agregar el CHECK reconstruye la tabla y valida las filas existentes; con decenas de filas es inmediato.
--
-- Rollback: V6_90__rollback.sql (descarta los CHECK y las columnas; solo se pierde el desglose de pedidos nuevos).
-- Script de ejecucion UNICA.
-- ============================================================================

ALTER TABLE order_items
    ADD COLUMN original_unit_price       DECIMAL(19,2) NULL
        COMMENT 'Precio minorista de lista al confirmar el pedido. NULL = pedido anterior al desglose.',
    ADD COLUMN discount_amount           DECIMAL(19,2) NULL
        COMMENT 'Descuento total de la linea: lista x cantidad - subtotal.',
    ADD COLUMN price_source              VARCHAR(16)   NULL
        COMMENT 'RETAIL, WHOLESALE o PROMOTION.',
    ADD COLUMN promotion_id              BIGINT        NULL
        COMMENT 'Promocion aplicada (la clave foranea la agrega la V7). Fuera de los CHECK.',
    ADD COLUMN promotion_name_snapshot   VARCHAR(255)  NULL
        COMMENT 'Nombre de la promocion al confirmar el pedido.',
    ADD COLUMN promotion_detail_snapshot VARCHAR(100)  NULL
        COMMENT 'Tipo o detalle de la promocion: 2x1, 3x2, 20 %...';

ALTER TABLE orders
    ADD COLUMN items_original_total      DECIMAL(19,2) NULL
        COMMENT 'Suma de precio de lista x cantidad de las lineas. NULL = pedido anterior al desglose.',
    ADD COLUMN promotions_discount_total DECIMAL(19,2) NULL
        COMMENT 'Descuentos totales de las lineas.';

ALTER TABLE order_items
    ADD CONSTRAINT chk_order_items_price_breakdown CHECK (
        (    original_unit_price IS NULL
         AND discount_amount IS NULL
         AND price_source IS NULL
         AND promotion_name_snapshot IS NULL
         AND promotion_detail_snapshot IS NULL)
        OR
        (    original_unit_price IS NOT NULL AND original_unit_price >= 0
         AND discount_amount IS NOT NULL AND discount_amount >= 0
         AND subtotal >= 0
         AND price_source IS NOT NULL
         AND price_source IN ('RETAIL', 'WHOLESALE', 'PROMOTION')
         AND original_unit_price * quantity - discount_amount = subtotal
         AND (   (price_source = 'PROMOTION'
                  AND promotion_name_snapshot IS NOT NULL
                  AND promotion_detail_snapshot IS NOT NULL)
              OR (price_source <> 'PROMOTION'
                  AND promotion_name_snapshot IS NULL
                  AND promotion_detail_snapshot IS NULL)))
    );

ALTER TABLE orders
    ADD CONSTRAINT chk_orders_discount_breakdown CHECK (
        (items_original_total IS NULL AND promotions_discount_total IS NULL)
        OR
        (    items_original_total IS NOT NULL
         AND promotions_discount_total IS NOT NULL
         AND promotions_discount_total >= 0
         AND items_original_total - promotions_discount_total = total)
    );
