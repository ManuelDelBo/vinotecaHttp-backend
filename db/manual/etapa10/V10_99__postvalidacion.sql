-- ============================================================================
-- Etapa 10 - Ubicacion geografica de las direcciones
-- Archivo : V10_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. Valida V10_01 y V10_02. Cualquier fila con estado 'FALTANTE' o 'ERROR' indica un problema.
-- ============================================================================

SET NAMES utf8mb4;

SELECT CONCAT(e.tabla, '.', e.columna, ': ', e.tipo, ' NULL') AS control,
       IF(c.COLUMN_NAME IS NULL, 'FALTANTE', 'OK') AS estado
  FROM (SELECT 'addresses' AS tabla, 'province' AS columna, 'varchar(100)' AS tipo
        UNION ALL SELECT 'addresses', 'country_code', 'varchar(2)'
        UNION ALL SELECT 'addresses', 'latitude', 'decimal(9,6)'
        UNION ALL SELECT 'addresses', 'longitude', 'decimal(9,6)'
        UNION ALL SELECT 'addresses', 'location_confirmed_at', 'datetime(6)'
        UNION ALL SELECT 'orders', 'delivery_province', 'varchar(100)'
        UNION ALL SELECT 'orders', 'delivery_country_code', 'varchar(2)'
        UNION ALL SELECT 'orders', 'delivery_latitude', 'decimal(9,6)'
        UNION ALL SELECT 'orders', 'delivery_longitude', 'decimal(9,6)') e
  LEFT JOIN information_schema.COLUMNS c
    ON c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = e.tabla AND c.COLUMN_NAME = e.columna
   AND c.COLUMN_TYPE = e.tipo AND c.IS_NULLABLE = 'YES';

SELECT CONCAT('restriccion ', e.nombre, ' activa') AS control,
       IF(t.CONSTRAINT_NAME IS NULL, 'FALTANTE', 'OK') AS estado
  FROM (SELECT 'chk_addresses_location_complete' AS nombre
        UNION ALL SELECT 'chk_addresses_latitude'
        UNION ALL SELECT 'chk_addresses_longitude'
        UNION ALL SELECT 'chk_addresses_country_code'
        UNION ALL SELECT 'chk_orders_delivery_location'
        UNION ALL SELECT 'chk_orders_delivery_latitude'
        UNION ALL SELECT 'chk_orders_delivery_longitude'
        UNION ALL SELECT 'chk_orders_delivery_country_code') e
  LEFT JOIN information_schema.TABLE_CONSTRAINTS t
    ON t.CONSTRAINT_SCHEMA = DATABASE() AND t.CONSTRAINT_NAME = e.nombre
   AND t.CONSTRAINT_TYPE = 'CHECK' AND t.ENFORCED = 'YES';

-- Informativo: recien aplicada la V10 son 0; despues de usar la aplicacion es esperable que crezcan.
SELECT (SELECT COUNT(*) FROM addresses
         WHERE province IS NOT NULL OR country_code IS NOT NULL OR latitude IS NOT NULL) AS direcciones_con_datos_nuevos,
       (SELECT COUNT(*) FROM orders
         WHERE delivery_province IS NOT NULL OR delivery_country_code IS NOT NULL OR delivery_latitude IS NOT NULL)
           AS pedidos_con_datos_nuevos,
       (SELECT COUNT(*) FROM addresses) AS direcciones,
       (SELECT COUNT(*) FROM orders) AS pedidos;
