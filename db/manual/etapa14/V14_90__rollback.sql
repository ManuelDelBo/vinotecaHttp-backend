-- ============================================================================
-- Etapa 14 - Permiso para confirmar pagos
-- Archivo : V14_90__rollback.sql
-- Tipo    : REVERSA. Antes detener el backend y volver a la version anterior (que, al arrancar, rehace las
--           asignaciones de EMPLOYEE). Quita la fila PAYMENT_CONFIRM, sus asignaciones y el valor del ENUM.
--           No toca pedidos ni pagos.
-- ============================================================================

SET NAMES utf8mb4;

DELETE rp FROM role_permits rp JOIN permit_entity p ON p.id = rp.permit_id WHERE p.permit = 'PAYMENT_CONFIRM';
DELETE FROM permit_entity WHERE permit = 'PAYMENT_CONFIRM';

SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');
SET @cambio := IF(@permit_enum LIKE '%''PAYMENT_CONFIRM''%',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ', REPLACE(@permit_enum, ',''PAYMENT_CONFIRM''', ''), ' NOT NULL'),
    'DO 0');
PREPARE sentencia FROM @cambio;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
