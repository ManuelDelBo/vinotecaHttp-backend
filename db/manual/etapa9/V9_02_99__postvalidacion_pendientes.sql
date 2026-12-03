-- ============================================================================
-- Etapa 9 - Registro persistente de recursos de Cloudinary pendientes de eliminar
-- Archivo : V9_02_99__postvalidacion_pendientes.sql
-- Tipo    : SOLO LECTURA. Valida V9_02. Cualquier fila con estado 'FALTANTE' o 'ERROR' indica un problema.
-- ============================================================================

SELECT 'tabla cloudinary_pending_deletions (InnoDB, utf8mb4)' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions' AND ENGINE = 'InnoDB'
   AND TABLE_COLLATION = 'utf8mb4_0900_ai_ci';

SELECT 'columnas (8): id, public_id, reason, attempts, last_error, created_at, last_attempt_at, completed_at' AS control,
       IF(COUNT(*) = 8, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions'
   AND COLUMN_NAME IN ('id', 'public_id', 'reason', 'attempts', 'last_error', 'created_at', 'last_attempt_at', 'completed_at');

SELECT 'public_id: VARCHAR(255) NOT NULL, colacion utf8mb4_bin' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions' AND COLUMN_NAME = 'public_id'
   AND COLUMN_TYPE = 'varchar(255)' AND IS_NULLABLE = 'NO' AND COLLATION_NAME = 'utf8mb4_bin';

SELECT 'reason VARCHAR(30) NOT NULL; attempts INT NOT NULL DEFAULT 0' AS control, IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions' AND IS_NULLABLE = 'NO'
   AND ((COLUMN_NAME = 'reason' AND COLUMN_TYPE = 'varchar(30)')
     OR (COLUMN_NAME = 'attempts' AND COLUMN_TYPE = 'int' AND COLUMN_DEFAULT = '0'));

SELECT 'last_error VARCHAR(500), last_attempt_at y completed_at DATETIME(6): NULL' AS control,
       IF(COUNT(*) = 3, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions' AND IS_NULLABLE = 'YES'
   AND ((COLUMN_NAME = 'last_error' AND COLUMN_TYPE = 'varchar(500)')
     OR (COLUMN_NAME IN ('last_attempt_at', 'completed_at') AND COLUMN_TYPE = 'datetime(6)'));

SELECT 'created_at DATETIME(6) NOT NULL' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions' AND COLUMN_NAME = 'created_at'
   AND COLUMN_TYPE = 'datetime(6)' AND IS_NULLABLE = 'NO';

SELECT 'id: BIGINT AUTO_INCREMENT, clave primaria' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions' AND COLUMN_NAME = 'id'
   AND COLUMN_TYPE = 'bigint' AND EXTRA LIKE '%auto_increment%' AND COLUMN_KEY = 'PRI';

SELECT 'indice unico uk_cloudinary_pending_public_id (public_id)' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions'
   AND INDEX_NAME = 'uk_cloudinary_pending_public_id' AND NON_UNIQUE = 0 AND COLUMN_NAME = 'public_id' AND SEQ_IN_INDEX = 1;

SELECT 'indice idx_cloudinary_pending_open (completed_at, created_at)' AS control, IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions'
   AND INDEX_NAME = 'idx_cloudinary_pending_open' AND NON_UNIQUE = 1
   AND ((SEQ_IN_INDEX = 1 AND COLUMN_NAME = 'completed_at') OR (SEQ_IN_INDEX = 2 AND COLUMN_NAME = 'created_at'));

SELECT 'restricciones CHECK (reason y attempts)' AS control, IF(COUNT(*) = 2, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions' AND CONSTRAINT_TYPE = 'CHECK'
   AND CONSTRAINT_NAME IN ('chk_cloudinary_pending_reason', 'chk_cloudinary_pending_attempts');

-- Una tabla recien creada esta vacia (si ya se uso, este dato es informativo, no un error)
SELECT COUNT(*) AS pendientes_registrados,
       COALESCE(SUM(completed_at IS NULL), 0) AS sin_completar
  FROM cloudinary_pending_deletions;
