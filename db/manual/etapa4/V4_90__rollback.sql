-- ============================================================================
-- Etapa 4 - Fecha de nacimiento y mayoria de edad
-- Archivo : V4_90__rollback.sql
-- Tipo    : DDL de reversa de V4_01
--
-- ############################################################################
-- ##  ADVERTENCIA: NO RECUPERA DATOS.                                       ##
-- ##  Borra la columna users.birth_date con todas las fechas cargadas        ##
-- ##  (las ficticias del backfill y las que ingresaron los usuarios nuevos). ##
-- ##  Antes de ejecutar: backup completo verificado y autorizacion explicita.##
-- ############################################################################
--
-- Antes de revertir, desplegar la version de la aplicacion SIN esta funcion:
-- la actual no arranca sin la columna (ddl-auto=validate).
-- ============================================================================

ALTER TABLE users
    DROP COLUMN birth_date;
