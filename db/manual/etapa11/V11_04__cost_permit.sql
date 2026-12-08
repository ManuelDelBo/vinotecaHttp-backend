-- ============================================================================
-- Etapa 11 - Costos de compra y costo promedio ponderado
-- Archivo : V11_04__cost_permit.sql
-- Tipo    : Agrega COST_READ (ADMIN y EMPLOYEE) y PROFITABILITY_READ (solo ADMIN) al ENUM de permisos. El alta de las filas y
--           su asignacion a los roles las hace la aplicacion al arrancar.
-- ============================================================================

SET NAMES utf8mb4;

SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''COST_READ''%',
    'SELECT ''COST_READ ya esta en el ENUM'' AS aviso',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ',
           LEFT(@permit_enum, CHAR_LENGTH(@permit_enum) - 1), ',''COST_READ'') NOT NULL'));
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''PROFITABILITY_READ''%',
    'SELECT ''PROFITABILITY_READ ya esta en el ENUM'' AS aviso',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ',
           LEFT(@permit_enum, CHAR_LENGTH(@permit_enum) - 1), ',''PROFITABILITY_READ'') NOT NULL'));
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
