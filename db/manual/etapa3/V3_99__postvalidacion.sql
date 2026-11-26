-- ============================================================================
-- Etapa 3 - Verificacion de correo electronico
-- Archivo : V3_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA
--
-- Confirma que V3_01 dejo los objetos esperados y que los usuarios existentes
-- quedaron verificados. Cualquier fila con estado 'FALTANTE' o 'ERROR' indica un
-- problema.
-- ============================================================================

SELECT 'columna users.email_verified_at' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'users'
   AND COLUMN_NAME = 'email_verified_at' AND DATA_TYPE = 'datetime' AND IS_NULLABLE = 'YES';

SELECT 'tabla email_verification_tokens' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'email_verification_tokens';

SELECT 'columnas de tokens (7)' AS control,
       IF(COUNT(*) = 7, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'email_verification_tokens';

SELECT 'indices de tokens (unico por hash, usuario+fecha, vencimiento)' AS control,
       IF(COUNT(DISTINCT INDEX_NAME) >= 3, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'email_verification_tokens'
   AND INDEX_NAME IN ('uk_email_verification_token_hash',
                      'idx_email_verification_user_created',
                      'idx_email_verification_expires');

SELECT 'clave foranea tokens -> users' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.REFERENTIAL_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'email_verification_tokens'
   AND CONSTRAINT_NAME = 'fk_email_verification_user' AND DELETE_RULE = 'CASCADE';

-- Backfill: ningun usuario existente puede haber quedado sin verificar.
-- Correr justo despues de V3_01 y ANTES de desplegar la aplicacion: una vez que esta
-- en marcha, los registros nuevos pendientes de verificar lo harian aparecer como ERROR.
SELECT 'usuarios sin verificar tras el backfill' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM users
 WHERE email_verified_at IS NULL;
