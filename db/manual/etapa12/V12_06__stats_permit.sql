-- ============================================================================
-- Etapa 12 - Datos historicos, inventario y permisos para estadisticas
-- Archivo : V12_06__stats_permit.sql
-- Tipo    : Agrega STATS_READ al ENUM de permisos. La fila y su asignacion (ADMIN y EMPLOYEE) las hace la aplicacion al arrancar.
-- ============================================================================

SET NAMES utf8mb4;

SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''STATS_READ''%',
    'SELECT ''STATS_READ ya esta en el ENUM'' AS aviso',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ',
           LEFT(@permit_enum, CHAR_LENGTH(@permit_enum) - 1), ',''STATS_READ'') NOT NULL'));
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
