-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_00__prevalidacion.sql
-- Tipo    : SOLO LECTURA. Antes (cualquier BLOQUEO impide aplicar) y despues: desde la seccion 3 la salida es identica sobre
--           los mismos datos (antes de arrancar el backend nuevo, que agrega el permiso STATS_READ).
-- ============================================================================

SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';
SET SESSION group_concat_max_len = 100000000;

SELECT '1. base y estado' AS seccion;
SELECT DATABASE() AS esquema_actual, @@version AS version_mysql;

SELECT IF(COUNT(*) = 2, 'V12_01 YA aplicada', IF(COUNT(*) = 0, 'V12_01 NO aplicada', 'ESTADO PARCIAL')) AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME IN ('approved_at', 'approved_at_source');

SELECT IF(COUNT(*) = 10, 'V12_02 YA aplicada', IF(COUNT(*) = 0, 'V12_02 NO aplicada', 'ESTADO PARCIAL')) AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME IN ('snapshot_recorded_at', 'product_id_snapshot', 'category_id_snapshot', 'category_name_snapshot', 'brand_id_snapshot', 'brand_name_snapshot', 'supplier_id_snapshot', 'supplier_name_snapshot', 'campaign_id_snapshot', 'campaign_name_snapshot');

SELECT IF(COUNT(*) = 2, 'V12_03 YA aplicada', IF(COUNT(*) = 0, 'V12_03 NO aplicada', 'ESTADO PARCIAL')) AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('products', 'product_variants') AND COLUMN_NAME = 'created_at';

SELECT IF(COUNT(*) = 3, 'V12_04 y V12_05 YA aplicadas', IF(COUNT(*) = 0, 'V12_04 y V12_05 NO aplicadas', 'ESTADO PARCIAL')) AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('inventory_snapshot_runs', 'inventory_snapshots', 'stock_settings');

SELECT '2. requisitos' AS seccion;
SELECT 'V11 aplicada (order_items.unit_cost y variantes con costo)' AS control, IF(COUNT(*) = 2, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND ((TABLE_NAME = 'order_items' AND COLUMN_NAME = 'unit_cost')
       OR (TABLE_NAME = 'product_variants' AND COLUMN_NAME = 'initial_cost_source'));
SELECT 'permit_entity.permit es un ENUM' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit' AND COLUMN_TYPE LIKE 'enum(%';

SELECT '3. conteo exacto de las tablas previas' AS seccion;
SELECT GROUP_CONCAT(CONCAT('SELECT ''', TABLE_NAME, ''' AS tabla, COUNT(*) AS filas FROM `', TABLE_NAME, '`')
                    ORDER BY TABLE_NAME SEPARATOR ' UNION ALL ')
  INTO @conteos
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_NAME NOT IN ('inventory_snapshot_runs', 'inventory_snapshots', 'stock_settings');
SET @conteos := CONCAT('SELECT * FROM (', @conteos, ') t ORDER BY tabla');
PREPARE sentencia FROM @conteos;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT '4. huellas de las tablas que cambia la V12 (sin sus columnas nuevas)' AS seccion;
SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments'
   AND COLUMN_NAME NOT IN ('approved_at', 'approved_at_source');
SET @huella := CONCAT('SELECT ''payments'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM payments');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items'
   AND COLUMN_NAME NOT IN ('snapshot_recorded_at', 'product_id_snapshot', 'category_id_snapshot', 'category_name_snapshot', 'brand_id_snapshot', 'brand_name_snapshot', 'supplier_id_snapshot', 'supplier_name_snapshot', 'campaign_id_snapshot', 'campaign_name_snapshot');
SET @huella := CONCAT('SELECT ''order_items'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM order_items');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'products'
   AND COLUMN_NAME NOT IN ('created_at');
SET @huella := CONCAT('SELECT ''products'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM products');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT GROUP_CONCAT(CONCAT('IF(`', COLUMN_NAME, '` IS NULL, ''N:'', CONCAT(''V:'', HEX(`', COLUMN_NAME, '`)))')
                    ORDER BY ORDINAL_POSITION SEPARATOR ', ')
  INTO @cols
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants'
   AND COLUMN_NAME NOT IN ('created_at');
SET @huella := CONCAT('SELECT ''product_variants'' AS tabla, COUNT(*) AS filas, SHA2(COALESCE(GROUP_CONCAT(SHA2(CONCAT_WS(CHAR(31), ',
    @cols, '), 256) ORDER BY id SEPARATOR ''''), ''''), 256) AS huella FROM product_variants');
PREPARE sentencia FROM @huella;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

