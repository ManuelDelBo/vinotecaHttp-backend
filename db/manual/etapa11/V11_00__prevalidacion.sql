-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_00__prevalidacion.sql
-- Tipo    : SOLO LECTURA. Se ejecuta ANTES (cualquier BLOQUEO impide aplicar) y DESPUES: desde la seccion 3 la salida es identica
--           sobre los mismos datos (antes de arrancar el backend nuevo, que agrega los permisos COST_READ y PROFITABILITY_READ).
-- ============================================================================

SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';
SET SESSION group_concat_max_len = 100000000;

SELECT '1. base y estado' AS seccion;
SELECT DATABASE() AS esquema_actual, @@version AS version_mysql;

SELECT IF(COUNT(*) = 7, 'V11_01 YA aplicada', IF(COUNT(*) = 0, 'V11_01 NO aplicada', 'ESTADO PARCIAL')) AS estado_v11_01
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants' AND COLUMN_NAME IN ('average_cost', 'cost_source', 'cost_initialized_at', 'cost_initialized_by_user_id', 'initial_cost_eligible', 'initial_cost', 'initial_cost_source');

SELECT IF(COUNT(*) = 4, 'V11_02 YA aplicada', IF(COUNT(*) = 0, 'V11_02 NO aplicada', 'ESTADO PARCIAL')) AS estado_v11_02
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stock_movements' AND COLUMN_NAME IN ('unit_cost', 'average_cost_after', 'supplier_id', 'received_on');

SELECT IF(COUNT(*) = 2, 'V11_03 YA aplicada', IF(COUNT(*) = 0, 'V11_03 NO aplicada', 'ESTADO PARCIAL')) AS estado_v11_03
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME IN ('unit_cost', 'unit_cost_source');

SELECT '2. requisitos' AS seccion;
SELECT 'V10 aplicada (orders.delivery_latitude)' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'orders' AND COLUMN_NAME = 'delivery_latitude';
SELECT 'permit_entity.permit es un ENUM' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit' AND COLUMN_TYPE LIKE 'enum(%';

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

SELECT '4. huellas de las tablas que cambia la V11 (sin sus columnas nuevas; incluyen stock y precios)' AS seccion;
SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants'
   AND COLUMN_NAME NOT IN ('average_cost', 'cost_source', 'cost_initialized_at', 'cost_initialized_by_user_id', 'initial_cost_eligible', 'initial_cost', 'initial_cost_source');
SET @huella := CONCAT('SELECT ''product_variants'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM product_variants');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stock_movements'
   AND COLUMN_NAME NOT IN ('unit_cost', 'average_cost_after', 'supplier_id', 'received_on');
SET @huella := CONCAT('SELECT ''stock_movements'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM stock_movements');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items'
   AND COLUMN_NAME NOT IN ('unit_cost', 'unit_cost_source');
SET @huella := CONCAT('SELECT ''order_items'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM order_items');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

