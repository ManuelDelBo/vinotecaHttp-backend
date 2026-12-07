-- ============================================================================
-- Etapa 10 - Ubicacion geografica de las direcciones
-- Archivo : V10_02__order_delivery_location.sql
-- Motor   : MySQL 8.0
-- Tipo    : DDL aditivo sobre UNA tabla (orders): 4 columnas NULL y 4 CHECK. No modifica ninguna fila.
--
-- Requiere: V10_00 sin 'BLOQUEO' y backup logico completo verificado. Se aplica despues de V10_01.
-- Completan la copia de la direccion que cada pedido guarda al confirmarse. Los pedidos existentes quedan en NULL.
--
-- Una sola sentencia ALTER: o se aplica completa o no se aplica. Script de ejecucion UNICA.
-- Rollback: V10_90__rollback.sql.
-- ============================================================================

ALTER TABLE orders
    ADD COLUMN delivery_province     VARCHAR(100) NULL,
    ADD COLUMN delivery_country_code VARCHAR(2)   NULL,
    ADD COLUMN delivery_latitude     DECIMAL(9,6) NULL,
    ADD COLUMN delivery_longitude    DECIMAL(9,6) NULL,
    ADD CONSTRAINT chk_orders_delivery_location CHECK ((delivery_latitude IS NULL) = (delivery_longitude IS NULL)),
    ADD CONSTRAINT chk_orders_delivery_latitude CHECK (delivery_latitude BETWEEN -90 AND 90),
    ADD CONSTRAINT chk_orders_delivery_longitude CHECK (delivery_longitude BETWEEN -180 AND 180),
    ADD CONSTRAINT chk_orders_delivery_country_code CHECK (REGEXP_LIKE(delivery_country_code, '^[A-Z]{2}$', 'c'));
