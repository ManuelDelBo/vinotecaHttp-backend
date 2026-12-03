-- ============================================================================
-- Etapa 7 - Campanas y promociones
-- Archivo : V7_90__rollback.sql
-- Tipo    : DDL de reversa. NO ejecutar salvo que haga falta volver atras.
--
-- Efecto (se pierde todo lo creado con la funcion):
--   1. Quita la clave foranea order_items.promotion_id -> promotions y su indice (la columna y sus valores quedan: la V6 la creo).
--   2. Elimina promotion_scopes, promotion_variants, promotions y campaigns (con sus datos).
--   2b. Quita el valor por defecto que V7_01 le fijo a role_permits.permits_id (columna heredada de la base de desarrollo).
--   3. Elimina las asignaciones a roles y las filas de los 14 permisos nuevos (la aplicacion las inserta al arrancar) y
--      quita esos valores del ENUM de permit_entity. Ningun otro permiso ni rol se toca.
--
-- Los importes y el historial de los pedidos NO cambian: conservan el nombre y el detalle de la promocion como texto.
-- Orden: si se aplico una etapa posterior que dependa de estas tablas (V8), revertirla antes.
-- Antes de revertir, desplegar la version de la aplicacion SIN esta funcion: la actual no arranca sin las tablas
-- (ddl-auto=validate) y al arrancar volveria a insertar los permisos.
-- ============================================================================

-- DROP FOREIGN KEY no borra el indice que MySQL creo con la clave: se quita tambien (la tabla vuelve a ser la de antes).
ALTER TABLE order_items DROP FOREIGN KEY fk_order_items_promotion, DROP INDEX fk_order_items_promotion;

DROP TABLE promotion_scopes;
DROP TABLE promotion_variants;
DROP TABLE promotions;
DROP TABLE campaigns;

DELETE FROM role_permits
 WHERE permit_id IN (SELECT id FROM permit_entity
                      WHERE permit IN ('CAMPAIGN_CREATE', 'CAMPAIGN_READ', 'CAMPAIGN_LIST', 'CAMPAIGN_UPDATE',
                                       'CAMPAIGN_ACTIVATE', 'CAMPAIGN_DEACTIVATE', 'CAMPAIGN_SEND_EMAIL',
                                       'PROMOTION_CREATE', 'PROMOTION_READ', 'PROMOTION_LIST', 'PROMOTION_UPDATE',
                                       'PROMOTION_ACTIVATE', 'PROMOTION_DEACTIVATE',
                                       'PROMOTION_MANAGE_SCOPE'));

DELETE FROM permit_entity
 WHERE permit IN ('CAMPAIGN_CREATE', 'CAMPAIGN_READ', 'CAMPAIGN_LIST', 'CAMPAIGN_UPDATE',
                  'CAMPAIGN_ACTIVATE', 'CAMPAIGN_DEACTIVATE', 'CAMPAIGN_SEND_EMAIL',
                  'PROMOTION_CREATE', 'PROMOTION_READ', 'PROMOTION_LIST', 'PROMOTION_UPDATE',
                  'PROMOTION_ACTIVATE', 'PROMOTION_DEACTIVATE', 'PROMOTION_MANAGE_SCOPE');

-- Se quitan del ENUM exactamente los valores que agrego V7_01 (el resto de la definicion queda igual).
SET @permit_enum := (SELECT COLUMN_TYPE FROM information_schema.COLUMNS
                      WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'permit_entity' AND COLUMN_NAME = 'permit');

SET @enum_original := @permit_enum;
SET @enum_original := REPLACE(@enum_original, ',''CAMPAIGN_CREATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''CAMPAIGN_READ''', '');
SET @enum_original := REPLACE(@enum_original, ',''CAMPAIGN_LIST''', '');
SET @enum_original := REPLACE(@enum_original, ',''CAMPAIGN_UPDATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''CAMPAIGN_ACTIVATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''CAMPAIGN_DEACTIVATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''CAMPAIGN_SEND_EMAIL''', '');
SET @enum_original := REPLACE(@enum_original, ',''PROMOTION_CREATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''PROMOTION_READ''', '');
SET @enum_original := REPLACE(@enum_original, ',''PROMOTION_LIST''', '');
SET @enum_original := REPLACE(@enum_original, ',''PROMOTION_UPDATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''PROMOTION_ACTIVATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''PROMOTION_DEACTIVATE''', '');
SET @enum_original := REPLACE(@enum_original, ',''PROMOTION_MANAGE_SCOPE''', '');

SET @alter_permisos := IF(@enum_original = @permit_enum,
    'SELECT ''El ENUM de permisos no contiene los valores de la V7: nada que quitar'' AS aviso',
    CONCAT('ALTER TABLE permit_entity MODIFY COLUMN permit ', @enum_original, ' NOT NULL'));

PREPARE sentencia FROM @alter_permisos;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;

-- Vuelve a dejar role_permits.permits_id sin valor por defecto, como estaba (solo si V7_01 se lo fijo: DEFAULT 0).
SET @alter_heredada := (SELECT IF(COUNT(*) = 1,
    'ALTER TABLE role_permits ALTER COLUMN permits_id DROP DEFAULT',
    'SELECT ''role_permits.permits_id no tiene el valor por defecto de la V7: nada que hacer'' AS aviso')
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'role_permits' AND COLUMN_NAME = 'permits_id'
   AND IS_NULLABLE = 'NO' AND COLUMN_DEFAULT = '0');

PREPARE sentencia FROM @alter_heredada;
EXECUTE sentencia;
DEALLOCATE PREPARE sentencia;
