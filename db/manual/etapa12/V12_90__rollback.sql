-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_90__rollback.sql
-- Tipo    : REVERSA. Antes desplegar la version anterior. Se DETIENE si hay datos registrados despues de la migracion (aprobaciones,
--           ventas, altas, capturas o un stock minimo cambiado), salvo SET @v12_aceptar_perdida := 1; en la misma sesion
--           (decidirlo con backup). Lo recuperado por V12_07 se puede volver a generar y no la detiene.
-- ============================================================================

SET NAMES utf8mb4;

SET @perdida := 0;

SET @n := 0;
SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME = 'approved_at');
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @n FROM payments WHERE approved_at_source = ''RECORDED''', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
SET @perdida := @perdida + @n;

SET @n := 0;
SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME = 'snapshot_recorded_at');
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @n FROM order_items WHERE snapshot_recorded_at IS NOT NULL', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
SET @perdida := @perdida + @n;

SET @n := 0;
SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'products' AND COLUMN_NAME = 'created_at');
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @n FROM products WHERE created_at IS NOT NULL', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
SET @perdida := @perdida + @n;

SET @n := 0;
SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants' AND COLUMN_NAME = 'created_at');
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @n FROM product_variants WHERE created_at IS NOT NULL AND NOT (initial_cost_source <=> ''DECLARED'' AND created_at <=> cost_initialized_at)', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
SET @perdida := @perdida + @n;

SET @n := 0;
SET @hay := (SELECT COUNT(*) FROM information_schema.TABLES
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'stock_settings');
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @n FROM stock_settings WHERE low_stock_threshold <> 10 OR updated_at IS NOT NULL', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
SET @perdida := @perdida + @n;

SET @n := 0;
SET @hay := (SELECT COUNT(*) FROM information_schema.TABLES
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'inventory_snapshot_runs');
SET @consulta := IF(@hay = 1, 'SELECT COUNT(*) INTO @n FROM inventory_snapshot_runs', 'DO 0');
PREPARE sentencia FROM @consulta;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
SET @perdida := @perdida + @n;

SELECT @perdida AS registros_que_se_perderian;
SET @guarda := IF(@perdida > 0 AND COALESCE(@v12_aceptar_perdida, 0) <> 1,
    'DROP TABLE v12_detenido_hay_datos_que_se_perderian', 'DO 0');
PREPARE sentencia FROM @guarda;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'payments' AND COLUMN_NAME = 'approved_at');
SET @cambio := IF(@hay = 1, 'ALTER TABLE payments DROP CHECK chk_payments_approval_source, DROP CHECK chk_payments_approval_source_value, DROP COLUMN approved_at, DROP COLUMN approved_at_source', 'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'order_items' AND COLUMN_NAME = 'snapshot_recorded_at');
SET @cambio := IF(@hay = 1, 'ALTER TABLE order_items DROP FOREIGN KEY fk_order_items_product_snapshot, DROP FOREIGN KEY fk_order_items_category_snapshot, DROP FOREIGN KEY fk_order_items_brand_snapshot, DROP FOREIGN KEY fk_order_items_supplier_snapshot, DROP FOREIGN KEY fk_order_items_campaign_snapshot, DROP INDEX fk_order_items_product_snapshot, DROP INDEX fk_order_items_category_snapshot, DROP INDEX fk_order_items_brand_snapshot, DROP INDEX fk_order_items_supplier_snapshot, DROP INDEX fk_order_items_campaign_snapshot, DROP COLUMN snapshot_recorded_at, DROP COLUMN product_id_snapshot, DROP COLUMN category_id_snapshot, DROP COLUMN category_name_snapshot, DROP COLUMN brand_id_snapshot, DROP COLUMN brand_name_snapshot, DROP COLUMN supplier_id_snapshot, DROP COLUMN supplier_name_snapshot, DROP COLUMN campaign_id_snapshot, DROP COLUMN campaign_name_snapshot', 'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'products' AND COLUMN_NAME = 'created_at');
SET @cambio := IF(@hay = 1, 'ALTER TABLE products DROP COLUMN created_at', 'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @hay := (SELECT COUNT(*) FROM information_schema.COLUMNS
              WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_variants' AND COLUMN_NAME = 'created_at');
SET @cambio := IF(@hay = 1, 'ALTER TABLE product_variants DROP COLUMN created_at', 'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

DROP TABLE IF EXISTS inventory_snapshots;
DROP TABLE IF EXISTS inventory_snapshot_runs;
DROP TABLE IF EXISTS stock_settings;

-- Permiso: asignaciones, fila y valor del ENUM.
DELETE FROM role_permits WHERE permit_id IN (SELECT id FROM permit_entity WHERE permit = 'STATS_READ');
DELETE FROM permit_entity WHERE permit = 'STATS_READ';
SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''STATS_READ''%',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ', REPLACE(@permit_enum, ',''STATS_READ''', ''), ' NOT NULL'),
    'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
