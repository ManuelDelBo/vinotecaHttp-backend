-- ============================================================================
-- Etapa 4 - Fecha de nacimiento y mayoria de edad
-- Archivo : V4_01__birth_date.sql
-- Version : 1.0 (propuesta, NO ejecutada en la base de desarrollo)
-- Motor   : MySQL 8.0
-- Tipo    : DDL + una actualizacion de datos (backfill con una fecha FICTICIA)
--
-- Requiere:
--   - Los scripts de db/manual/etapa2 y db/manual/etapa3 ya aplicados.
--   - Backup logico completo verificado.
--   - Aplicarlo ANTES de desplegar la version de la aplicacion que lo usa: la aplicacion
--     arranca con ddl-auto=validate y no inicia sin la columna users.birth_date.
--   - Ejecutarlo COMPLETO en UNA sola sesion (usa una variable de sesion).
--
-- Efecto:
--   1. users.birth_date DATE NULL           (la columna se crea primero permitiendo nulos)
--   2. BACKFILL: TODOS los usuarios existentes reciben la MISMA fecha ficticia, calculada
--      a partir de la fecha de ejecucion (hoy menos 18 anios): quedan con exactamente 18
--      anios el dia en que se ejecuta. Es la unica modificacion de datos; no se toca
--      ninguna otra columna ni ninguna otra tabla.
--   3. users.birth_date DATE NOT NULL       (una vez completados todos los registros)
--
-- Decisiones:
--   - DATE (no DATETIME): es un dato de calendario, sin hora ni zona horaria; en Java es LocalDate.
--   - La fecha ficticia usa CURDATE() del SERVIDOR MySQL (su zona horaria). El resultado es una
--     fecha de «hoy menos 18 anios»; el 29 de febrero MySQL la ajusta al 28 de febrero.
--   - Los datos actuales son ficticios (confirmado por el responsable del proyecto): por eso se
--     permite asignar una fecha ficticia. Con datos reales esta migracion NO serviria.
--   - Los usuarios nuevos ingresan su propia fecha y la aplicacion exige que sea de una persona
--     mayor de 18 anios (validacion en el backend y en el frontend).
--
-- Rollback: V4_90__rollback.sql (descarta la columna y, con ella, las fechas cargadas).
-- ============================================================================

SET @birth_date_ficticia = DATE_SUB(CURDATE(), INTERVAL 18 YEAR);

ALTER TABLE users
    ADD COLUMN birth_date DATE NULL;

UPDATE users
   SET birth_date = @birth_date_ficticia
 WHERE birth_date IS NULL;

ALTER TABLE users
    MODIFY COLUMN birth_date DATE NOT NULL;
