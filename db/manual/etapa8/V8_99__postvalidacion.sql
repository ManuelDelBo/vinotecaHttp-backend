-- ============================================================================
-- Etapa 8 - Correo simple al publicar una campana
-- Archivo : V8_99__postvalidacion.sql
-- Tipo    : SOLO LECTURA. Cualquier fila con estado 'FALTANTE' o 'ERROR' indica un problema.
-- ============================================================================

SELECT 'campaigns.send_email_on_publish: BIT(1) NOT NULL con valor por defecto 0' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'send_email_on_publish'
   AND COLUMN_TYPE = 'bit(1)' AND IS_NULLABLE = 'NO' AND COLUMN_DEFAULT = 'b''0''';

SELECT 'columnas del correo manual eliminadas (last_email_sent_at, last_email_recipients)' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns'
   AND COLUMN_NAME IN ('last_email_sent_at', 'last_email_recipients');

SELECT 'restriccion chk_campaigns_email eliminada' AS control, IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND CONSTRAINT_NAME = 'chk_campaigns_email';

SELECT 'restricciones restantes de campaigns (fechas)' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND CONSTRAINT_NAME = 'chk_campaigns_window';

SELECT 'columnas de campaigns (12)' AS control, IF(COUNT(*) = 12, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns'
   AND COLUMN_NAME IN ('id', 'external_id', 'name', 'description', 'slug', 'cover_image_path', 'start_at', 'end_at',
                       'active', 'send_email_on_publish', 'created_at', 'updated_at');

-- Ninguna campana existente cambia de comportamiento: todas quedan sin correo al publicar.
SELECT 'campanas con la casilla marcada tras la migracion (deben ser 0)' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM campaigns WHERE send_email_on_publish <> b'0';

-- Informativo
SELECT (SELECT COUNT(*) FROM campaigns) AS campanas, (SELECT COUNT(*) FROM promotions) AS promociones;
