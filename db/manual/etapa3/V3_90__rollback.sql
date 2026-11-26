-- ============================================================================
-- Etapa 3 - Verificacion de correo electronico
-- Archivo : V3_90__rollback.sql
-- Tipo    : DDL de reversa de V3_01
--
-- ############################################################################
-- ##  ADVERTENCIA: NO RECUPERA DATOS.                                       ##
-- ##  Borra la tabla de tokens y la columna users.email_verified_at. Los     ##
-- ##  usuarios que estaban pendientes de verificacion pasan a ser usuarios   ##
-- ##  comunes (podrian iniciar sesion sin haber verificado su correo).       ##
-- ##  Antes de ejecutar: backup completo verificado y autorizacion explicita.##
-- ############################################################################
--
-- Antes de revertir, desplegar la version de la aplicacion SIN esta funcion:
-- la actual no arranca sin estos objetos (ddl-auto=validate).
-- ============================================================================

DROP TABLE email_verification_tokens;

ALTER TABLE users
    DROP COLUMN email_verified_at;
