-- ============================================================================
-- Etapa 10 - Ubicacion geografica de las direcciones
-- Archivo : V10_00__prevalidacion.sql
-- Tipo    : SOLO LECTURA (SELECT, variables de sesion y PREPARE de SELECT; no modifica datos ni estructura).
--
-- Se ejecuta ANTES de V10_01 (cualquier fila 'BLOQUEO' impide aplicar) y se vuelve a ejecutar DESPUES: las secciones
-- 3 y 4 excluyen las columnas que agrega la V10, asi que sobre los mismos datos su salida es IDENTICA antes, despues y
-- tras V10_90.
-- ============================================================================

SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';
SET SESSION group_concat_max_len = 100000000;

-- ---------------------------------------------------------------- 1. base y estado

SELECT '1. base y estado' AS seccion;

SELECT DATABASE() AS esquema_actual, @@version AS version_mysql;

SELECT IF(COUNT(*) = 5, 'V10_01 YA aplicada', IF(COUNT(*) = 0, 'V10_01 NO aplicada', 'ESTADO PARCIAL')) AS estado_v10_01
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'addresses'
   AND COLUMN_NAME IN ('province', 'country_code', 'latitude', 'longitude', 'location_confirmed_at');

SELECT IF(COUNT(*) = 4, 'V10_02 YA aplicada', IF(COUNT(*) = 0, 'V10_02 NO aplicada', 'ESTADO PARCIAL')) AS estado_v10_02
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders'
   AND COLUMN_NAME IN ('delivery_province', 'delivery_country_code', 'delivery_latitude', 'delivery_longitude');

-- ---------------------------------------------------------------- 2. requisitos (BLOQUEO = no aplicar)

SELECT '2. requisitos' AS seccion;

-- Los CHECK se hacen cumplir desde MySQL 8.0.16
SELECT 'MySQL 8.0.16 o superior' AS control,
       IF(CAST(SUBSTRING_INDEX(@@version, '.', 1) AS UNSIGNED) > 8
          OR (CAST(SUBSTRING_INDEX(@@version, '.', 1) AS UNSIGNED) = 8
              AND (CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(@@version, '.', 2), '.', -1) AS UNSIGNED) > 0
                   OR CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(@@version, '-', 1), '.', -1) AS UNSIGNED) >= 16)),
          'OK', 'BLOQUEO') AS estado;

SELECT 'V9 aplicada (tabla cloudinary_pending_deletions)' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions';

SELECT 'orders tiene la copia de entrega de la V2 (delivery_zip_code)' AS control,
       IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'delivery_zip_code';

-- ---------------------------------------------------------------- 3. conteo exacto de todas las tablas

SELECT '3. conteo exacto de todas las tablas' AS seccion;

SELECT GROUP_CONCAT(CONCAT('SELECT ''', TABLE_NAME, ''' AS tabla, COUNT(*) AS filas FROM `', TABLE_NAME, '`')
                    ORDER BY TABLE_NAME SEPARATOR ' UNION ALL ')
  INTO @conteos
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE';

SET @conteos := CONCAT('SELECT * FROM (', @conteos, ') t ORDER BY tabla');
PREPARE sentencia FROM @conteos;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- ---------------------------------------------------------------- 4. huellas de las dos tablas que cambia la V10

-- Todas las columnas previas a la V10, en orden de posicion; filas ordenadas por id; N: = nulo, V: = valor (HEX).
SELECT '4. huellas de addresses y orders (sin las columnas de la V10)' AS seccion;

SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols_addresses
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'addresses'
   AND COLUMN_NAME NOT IN ('province', 'country_code', 'latitude', 'longitude', 'location_confirmed_at');

SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols_orders
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders'
   AND COLUMN_NAME NOT IN ('delivery_province', 'delivery_country_code', 'delivery_latitude', 'delivery_longitude');

SET @huella := CONCAT(
    'SELECT ''addresses'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols_addresses, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM addresses ',
    'UNION ALL SELECT ''orders'', COUNT(*), SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols_orders, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) FROM orders');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
