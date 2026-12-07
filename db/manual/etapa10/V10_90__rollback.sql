-- ============================================================================
-- Etapa 10 - Ubicacion geografica de las direcciones
-- Archivo : V10_90__rollback.sql
-- Tipo    : REVERSA de V10_01 y V10_02. Elimina las columnas nuevas y, con ellas, lo que guarden.
--
-- PROTECCION: si alguna direccion o algun pedido ya tiene provincia, pais o coordenadas, el script SE DETIENE sin
-- tocar nada (error por una tabla inexistente con un nombre explicativo). Para revertir igual, despues de decidirlo y
-- con backup, ejecutar en la MISMA sesion, antes del script:
--     SET @v10_aceptar_perdida := 1;
--
-- Antes: desplegar la version de la aplicacion anterior a la V10 (la actual no arranca sin estas columnas).
-- Sirve tambien si quedo aplicada solo una de las dos partes.
-- ============================================================================

SET NAMES utf8mb4;

SET @en_direcciones := (SELECT COUNT(*) FROM information_schema.COLUMNS
                         WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'addresses' AND COLUMN_NAME = 'latitude');
SET @en_pedidos := (SELECT COUNT(*) FROM information_schema.COLUMNS
                     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'delivery_latitude');

SET @datos_direcciones := 0;
SET @consulta := IF(@en_direcciones = 1,
    'SELECT COUNT(*) INTO @datos_direcciones FROM addresses WHERE province IS NOT NULL OR country_code IS NOT NULL OR latitude IS NOT NULL',
    'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @datos_pedidos := 0;
SET @consulta := IF(@en_pedidos = 1,
    'SELECT COUNT(*) INTO @datos_pedidos FROM orders WHERE delivery_province IS NOT NULL OR delivery_country_code IS NOT NULL OR delivery_latitude IS NOT NULL',
    'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT @datos_direcciones AS direcciones_con_datos_que_se_perderian,
       @datos_pedidos AS pedidos_con_datos_que_se_perderian;

SET @guarda := IF(@datos_direcciones + @datos_pedidos > 0 AND COALESCE(@v10_aceptar_perdida, 0) <> 1,
    'DROP TABLE v10_detenido_hay_ubicaciones_que_se_perderian',
    'DO 0');
PREPARE sentencia FROM @guarda;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @cambio := IF(@en_pedidos = 1,
    'ALTER TABLE orders DROP CHECK chk_orders_delivery_location, DROP CHECK chk_orders_delivery_latitude, DROP CHECK chk_orders_delivery_longitude, DROP CHECK chk_orders_delivery_country_code, DROP COLUMN delivery_province, DROP COLUMN delivery_country_code, DROP COLUMN delivery_latitude, DROP COLUMN delivery_longitude',
    'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @cambio := IF(@en_direcciones = 1,
    'ALTER TABLE addresses DROP CHECK chk_addresses_location_complete, DROP CHECK chk_addresses_latitude, DROP CHECK chk_addresses_longitude, DROP CHECK chk_addresses_country_code, DROP COLUMN province, DROP COLUMN country_code, DROP COLUMN latitude, DROP COLUMN longitude, DROP COLUMN location_confirmed_at',
    'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
