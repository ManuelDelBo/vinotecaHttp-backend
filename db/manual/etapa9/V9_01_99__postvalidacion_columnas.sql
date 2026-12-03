-- ============================================================================
-- Etapa 9 - Imagenes en Cloudinary (columnas nuevas)
-- Archivo : V9_01_99__postvalidacion_columnas.sql
-- Tipo    : SOLO LECTURA. Valida V9_01. Cualquier fila con estado 'FALTANTE' o 'ERROR' indica un problema.
-- ============================================================================

SELECT 'product_images.public_id: VARCHAR(255) NULL, colacion utf8mb4_bin' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_images' AND COLUMN_NAME = 'public_id'
   AND COLUMN_TYPE = 'varchar(255)' AND IS_NULLABLE = 'YES' AND COLLATION_NAME = 'utf8mb4_bin';

SELECT 'product_images.secure_url: VARCHAR(1000) NULL' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_images' AND COLUMN_NAME = 'secure_url'
   AND COLUMN_TYPE = 'varchar(1000)' AND IS_NULLABLE = 'YES';

SELECT 'campaigns.cover_public_id: VARCHAR(255) NULL, colacion utf8mb4_bin' AS control,
       IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'cover_public_id'
   AND COLUMN_TYPE = 'varchar(255)' AND IS_NULLABLE = 'YES' AND COLLATION_NAME = 'utf8mb4_bin';

SELECT 'campaigns.cover_secure_url: VARCHAR(1000) NULL' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'cover_secure_url'
   AND COLUMN_TYPE = 'varchar(1000)' AND IS_NULLABLE = 'YES';

-- Las columnas de respaldo siguen igual
SELECT 'product_images.image_path sigue VARCHAR(500) NOT NULL' AS control, IF(COUNT(*) = 1, 'OK', 'ERROR') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_images' AND COLUMN_NAME = 'image_path'
   AND COLUMN_TYPE = 'varchar(500)' AND IS_NULLABLE = 'NO';

SELECT 'campaigns.cover_image_path sigue VARCHAR(255) NULL' AS control, IF(COUNT(*) = 1, 'OK', 'ERROR') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'cover_image_path'
   AND COLUMN_TYPE = 'varchar(255)' AND IS_NULLABLE = 'YES';

-- Indices unicos: uno por tabla, sobre la columna correcta
SELECT 'indice unico uk_product_images_public_id (public_id)' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_images' AND INDEX_NAME = 'uk_product_images_public_id'
   AND NON_UNIQUE = 0 AND COLUMN_NAME = 'public_id' AND SEQ_IN_INDEX = 1;

SELECT 'indice unico uk_campaigns_cover_public_id (cover_public_id)' AS control, IF(COUNT(*) = 1, 'OK', 'FALTANTE') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND INDEX_NAME = 'uk_campaigns_cover_public_id'
   AND NON_UNIQUE = 0 AND COLUMN_NAME = 'cover_public_id' AND SEQ_IN_INDEX = 1;

-- Ninguna fila existente cambia: las columnas nuevas quedan vacias hasta la migracion de imagenes
-- (si ya se migraron imagenes, estas dos filas dejan de ser 0: es esperable y no un error de la V9)
SELECT 'product_images con valores en las columnas nuevas (0 antes de migrar imagenes)' AS control,
       COUNT(*) AS filas
  FROM product_images WHERE public_id IS NOT NULL OR secure_url IS NOT NULL;

SELECT 'campaigns con valores en las columnas nuevas (0 antes de migrar imagenes)' AS control,
       COUNT(*) AS filas
  FROM campaigns WHERE cover_public_id IS NOT NULL OR cover_secure_url IS NOT NULL;

-- Coherencia: un identificador sin URL (o al reves) es un registro a medio migrar
SELECT 'product_images con public_id y secure_url incoherentes (deben ser 0)' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM product_images WHERE (public_id IS NULL) <> (secure_url IS NULL);

SELECT 'campaigns con cover_public_id y cover_secure_url incoherentes (deben ser 0)' AS control,
       IF(COUNT(*) = 0, 'OK', 'ERROR') AS estado
  FROM campaigns WHERE (cover_public_id IS NULL) <> (cover_secure_url IS NULL);

-- Informativo
SELECT (SELECT COUNT(*) FROM product_images) AS imagenes_de_productos,
       (SELECT COUNT(*) FROM campaigns WHERE cover_image_path IS NOT NULL) AS campanas_con_portada;
