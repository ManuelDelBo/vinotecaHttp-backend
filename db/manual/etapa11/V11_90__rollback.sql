-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_90__rollback.sql
-- Tipo    : REVERSA. Antes desplegar la version anterior. Se DETIENE si hay costos cargados despues (no la estimacion automatica), salvo SET @v11_aceptar_perdida := 1; en la
--           misma sesion (decidirlo con backup).
-- ============================================================================

SET NAMES utf8mb4;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants' AND COLUMN_NAME = 'average_cost');
SET @datos_product_variants := 0;
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @datos_product_variants FROM product_variants WHERE average_cost IS NOT NULL AND NOT (cost_source = ''ESTIMATED_INITIAL_COST'' AND cost_initialized_by_user_id IS NULL)', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stock_movements' AND COLUMN_NAME = 'unit_cost');
SET @datos_stock_movements := 0;
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @datos_stock_movements FROM stock_movements WHERE unit_cost IS NOT NULL OR average_cost_after IS NOT NULL OR received_on IS NOT NULL', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME = 'unit_cost');
SET @datos_order_items := 0;
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @datos_order_items FROM order_items WHERE unit_cost IS NOT NULL', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SELECT @datos_product_variants AS variantes_con_costo, @datos_stock_movements AS movimientos_con_costo,
       @datos_order_items AS lineas_con_costo;

SET @guarda := IF(@datos_product_variants + @datos_stock_movements + @datos_order_items > 0
                  AND COALESCE(@v11_aceptar_perdida, 0) <> 1,
    'DROP TABLE v11_detenido_hay_costos_que_se_perderian', 'DO 0');
PREPARE sentencia FROM @guarda;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME = 'unit_cost');
SET @cambio := IF(@hay = 1, 'ALTER TABLE order_items DROP CHECK chk_order_items_unit_cost, DROP CHECK chk_order_items_cost_source, DROP COLUMN unit_cost, DROP COLUMN unit_cost_source', 'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stock_movements' AND COLUMN_NAME = 'unit_cost');
SET @cambio := IF(@hay = 1, 'ALTER TABLE stock_movements DROP FOREIGN KEY fk_stock_movements_supplier, DROP INDEX fk_stock_movements_supplier, DROP CHECK chk_movements_unit_cost, DROP CHECK chk_movements_average_cost, DROP CHECK chk_movements_receipt, DROP COLUMN unit_cost, DROP COLUMN average_cost_after, DROP COLUMN supplier_id, DROP COLUMN received_on', 'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants' AND COLUMN_NAME = 'average_cost');
SET @cambio := IF(@hay = 1, 'ALTER TABLE product_variants DROP CHECK chk_variants_initial_cost, DROP CHECK chk_variants_initial_source, DROP CHECK chk_variants_initial_source_value, DROP CHECK chk_variants_average_cost, DROP CHECK chk_variants_cost_source, DROP CHECK chk_variants_cost_source_value, DROP COLUMN average_cost, DROP COLUMN cost_source, DROP COLUMN cost_initialized_at, DROP COLUMN cost_initialized_by_user_id, DROP COLUMN initial_cost_eligible, DROP COLUMN initial_cost, DROP COLUMN initial_cost_source', 'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- Permisos: asignaciones, filas y valores del ENUM.
DELETE FROM role_permits WHERE permit_id IN (SELECT id FROM permit_entity WHERE permit IN ('COST_READ', 'PROFITABILITY_READ'));
DELETE FROM permit_entity WHERE permit IN ('COST_READ', 'PROFITABILITY_READ');
SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''PROFITABILITY_READ''%',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ', REPLACE(@permit_enum, ',''PROFITABILITY_READ''', ''), ' NOT NULL'),
    'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''COST_READ''%',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ', REPLACE(@permit_enum, ',''COST_READ''', ''), ' NOT NULL'),
    'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
