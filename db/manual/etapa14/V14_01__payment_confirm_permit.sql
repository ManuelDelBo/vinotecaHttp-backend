-- ============================================================================
-- Etapa 14 - Permiso para confirmar pagos
-- Archivo : V14_01__payment_confirm_permit.sql
-- Tipo    : Agrega PAYMENT_CONFIRM al ENUM de permisos. No toca filas. La fila y las asignaciones (ADMIN y EMPLOYEE,
--           este ultimo tambien con PAYMENT_READ) las hace la aplicacion al arrancar.
-- ============================================================================

SET NAMES utf8mb4;

SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''PAYMENT_CONFIRM''%',
    'SELECT ''PAYMENT_CONFIRM ya esta en el ENUM'' AS aviso',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ',
           LEFT(@permit_enum, CHAR_LENGTH(@permit_enum) - 1), ',''PAYMENT_CONFIRM'') NOT NULL'));
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
