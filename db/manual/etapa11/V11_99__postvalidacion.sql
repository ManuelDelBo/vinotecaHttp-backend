-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier FALTANTE o ERROR es un problema.
-- ============================================================================

SET NAMES utf8mb4;

SELECT CONCAT(e.tabla, '.', e.columna, ': ', e.tipo, ' NULL') AS control,
       IF(c.COLUMN_NAME IS NULL, 'FALTANTE', 'OK') AS estado
  FROM (SELECT 'product_variants' AS tabla, 'initial_cost' AS columna, 'decimal(19,4)' AS tipo
        UNION ALL SELECT 'product_variants', 'initial_cost_source', 'varchar(32)'
        UNION ALL SELECT 'product_variants', 'average_cost', 'decimal(19,4)'
        UNION ALL SELECT 'product_variants' AS tabla, 'cost_source' AS columna, 'varchar(32)' AS tipo
        UNION ALL SELECT 'product_variants' AS tabla, 'cost_initialized_at' AS columna, 'datetime(6)' AS tipo
        UNION ALL SELECT 'product_variants' AS tabla, 'cost_initialized_by_user_id' AS columna, 'bigint' AS tipo
        UNION ALL SELECT 'stock_movements' AS tabla, 'unit_cost' AS columna, 'decimal(19,4)' AS tipo
        UNION ALL SELECT 'stock_movements' AS tabla, 'average_cost_after' AS columna, 'decimal(19,4)' AS tipo
        UNION ALL SELECT 'stock_movements' AS tabla, 'supplier_id' AS columna, 'bigint' AS tipo
        UNION ALL SELECT 'stock_movements' AS tabla, 'received_on' AS columna, 'date' AS tipo
        UNION ALL SELECT 'order_items' AS tabla, 'unit_cost' AS columna, 'decimal(19,4)' AS tipo
        UNION ALL SELECT 'order_items' AS tabla, 'unit_cost_source' AS columna, 'varchar(32)' AS tipo) e
  LEFT JOIN information_schema.COLUMNS c
    ON c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = e.tabla AND c.COLUMN_NAME = e.columna
   AND c.COLUMN_TYPE = e.tipo AND c.IS_NULLABLE = 'YES';

SELECT 'product_variants.initial_cost_eligible: bit(1) NOT NULL, por defecto 0' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants' AND COLUMN_NAME = 'initial_cost_eligible'
   AND COLUMN_TYPE = 'bit(1)' AND IS_NULLABLE = 'NO' AND COLUMN_DEFAULT = 'b\'0\'';

SELECT CONCAT('restriccion ', e.nombre) AS control, IF(t.CONSTRAINT_NAME IS NULL, 'FALTANTE', 'OK') AS estado
  FROM (SELECT 'chk_variants_initial_cost' AS nombre
        UNION ALL SELECT 'chk_variants_initial_source'
        UNION ALL SELECT 'chk_variants_initial_source_value'
        UNION ALL SELECT 'chk_variants_average_cost'
        UNION ALL SELECT 'chk_variants_cost_source' AS nombre
        UNION ALL SELECT 'chk_variants_cost_source_value' AS nombre
        UNION ALL SELECT 'chk_movements_unit_cost' AS nombre
        UNION ALL SELECT 'chk_movements_average_cost' AS nombre
        UNION ALL SELECT 'chk_movements_receipt' AS nombre
        UNION ALL SELECT 'chk_order_items_unit_cost' AS nombre
        UNION ALL SELECT 'chk_order_items_cost_source' AS nombre
        UNION ALL SELECT 'fk_stock_movements_supplier' AS nombre) e
  LEFT JOIN information_schema.TABLE_CONSTRAINTS t
    ON t.CONSTRAINT_SCHEMA = DATABASE() AND t.CONSTRAINT_NAME = e.nombre;

SELECT 'COST_READ en el ENUM de permisos' AS control, IF(COLUMN_TYPE LIKE '%''COST_READ''%', 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit';
SELECT 'PROFITABILITY_READ en el ENUM de permisos' AS control, IF(COLUMN_TYPE LIKE '%''PROFITABILITY_READ''%', 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit';

SELECT 'variantes previas con costo inicial' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM product_variants WHERE initial_cost_eligible = b'1' AND average_cost IS NULL;

-- Informativo: recien aplicada, variantes_con_costo = variantes previas; movimientos y lineas, 0.
SELECT (SELECT COUNT(*) FROM product_variants WHERE average_cost IS NOT NULL) AS variantes_con_costo,
       (SELECT COUNT(*) FROM stock_movements WHERE unit_cost IS NOT NULL OR average_cost_after IS NOT NULL) AS movimientos_con_costo,
       (SELECT COUNT(*) FROM order_items WHERE unit_cost IS NOT NULL) AS lineas_con_costo;
