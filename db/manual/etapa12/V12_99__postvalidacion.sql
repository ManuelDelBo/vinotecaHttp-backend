-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier FALTANTE o ERROR es un problema.
-- ============================================================================

SET NAMES utf8mb4;

SELECT CONCAT(e.tabla, '.', e.columna, ': ', e.tipo) AS control, IF(c.COLUMN_NAME IS NULL, 'FALTANTE', 'OK') AS estado
  FROM (SELECT 'payments' AS tabla, 'approved_at' AS columna, 'datetime(6)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'payments' AS tabla, 'approved_at_source' AS columna, 'varchar(32)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'products' AS tabla, 'created_at' AS columna, 'datetime(6)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'product_variants' AS tabla, 'created_at' AS columna, 'datetime(6)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'snapshot_recorded_at' AS columna, 'datetime(6)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'product_id_snapshot' AS columna, 'bigint' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'category_id_snapshot' AS columna, 'bigint' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'category_name_snapshot' AS columna, 'varchar(255)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'brand_id_snapshot' AS columna, 'bigint' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'brand_name_snapshot' AS columna, 'varchar(255)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'supplier_id_snapshot' AS columna, 'bigint' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'supplier_name_snapshot' AS columna, 'varchar(255)' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'campaign_id_snapshot' AS columna, 'bigint' AS tipo, 'YES' AS nulo
        UNION ALL SELECT 'order_items' AS tabla, 'campaign_name_snapshot' AS columna, 'varchar(255)' AS tipo, 'YES' AS nulo) e
  LEFT JOIN information_schema.COLUMNS c
    ON c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = e.tabla AND c.COLUMN_NAME = e.columna
   AND c.COLUMN_TYPE = e.tipo AND c.IS_NULLABLE = e.nulo;

SELECT CONCAT('restriccion ', e.nombre) AS control, IF(t.CONSTRAINT_NAME IS NULL, 'FALTANTE', 'OK') AS estado
  FROM (SELECT 'chk_payments_approval_source' AS nombre
        UNION ALL SELECT 'chk_payments_approval_source_value' AS nombre
        UNION ALL SELECT 'fk_order_items_product_snapshot' AS nombre
        UNION ALL SELECT 'fk_order_items_category_snapshot' AS nombre
        UNION ALL SELECT 'fk_order_items_brand_snapshot' AS nombre
        UNION ALL SELECT 'fk_order_items_supplier_snapshot' AS nombre
        UNION ALL SELECT 'fk_order_items_campaign_snapshot' AS nombre
        UNION ALL SELECT 'chk_stock_settings_single' AS nombre
        UNION ALL SELECT 'chk_stock_settings_threshold' AS nombre
        UNION ALL SELECT 'uk_inventory_snapshots_variant_date' AS nombre
        UNION ALL SELECT 'fk_inventory_snapshots_variant' AS nombre
        UNION ALL SELECT 'uk_inventory_runs_success' AS nombre
        UNION ALL SELECT 'chk_inventory_runs_status' AS nombre
        UNION ALL SELECT 'chk_inventory_runs_timing' AS nombre) e
  LEFT JOIN information_schema.TABLE_CONSTRAINTS t
    ON t.CONSTRAINT_SCHEMA = DATABASE() AND t.CONSTRAINT_NAME = e.nombre;

SELECT 'STATS_READ en el ENUM de permisos' AS control, IF(COLUMN_TYPE LIKE '%''STATS_READ''%', 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit';

SELECT 'una sola configuracion de stock' AS control, IF(COUNT(*) = 1, 'OK', 'ERROR') AS estado FROM stock_settings;

SELECT 'pagos aprobados sin fecha de aprobacion' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM payments WHERE status = 'APPROVED' AND approved_at IS NULL;
SELECT 'fechas recuperadas iguales a created_at' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM payments WHERE approved_at_source = 'RECOVERED_FROM_CREATED_AT' AND approved_at <> created_at;
SELECT 'variantes con costo declarado sin fecha de alta' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM product_variants WHERE initial_cost_source = 'DECLARED' AND cost_initialized_at IS NOT NULL AND created_at IS NULL;

-- Informativo.
SELECT (SELECT COUNT(*) FROM payments WHERE approved_at_source = 'RECOVERED_FROM_CREATED_AT') AS pagos_recuperados,
       (SELECT COUNT(*) FROM product_variants WHERE created_at IS NOT NULL) AS variantes_con_alta,
       (SELECT COUNT(*) FROM product_variants WHERE created_at IS NULL) AS variantes_sin_alta,
       (SELECT COUNT(*) FROM products WHERE created_at IS NULL) AS productos_sin_alta,
       (SELECT COUNT(*) FROM order_items WHERE snapshot_recorded_at IS NULL) AS lineas_sin_snapshot,
       (SELECT low_stock_threshold FROM stock_settings WHERE id = 1) AS stock_minimo;
