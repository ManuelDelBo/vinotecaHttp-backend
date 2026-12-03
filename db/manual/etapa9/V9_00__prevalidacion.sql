-- ============================================================================
-- Etapa 9 - Imagenes en Cloudinary
-- Archivo : V9_00__prevalidacion.sql
-- Version : 1.0 (aplicada en la base de desarrollo el 2026-12-03, tras ensayo en una base descartable)
-- Tipo    : SOLO LECTURA (SELECT; no modifica datos ni estructura, ni crea tablas).
--
-- Se ejecuta ANTES de V9_01 y de V9_02. Cualquier fila 'BLOQUEO' impide aplicar el script correspondiente.
-- No hay que volver a ejecutar V8_00 despues de la V9: sus huellas incluyen todas las columnas de campaigns y cambian
-- al agregar las nuevas (V8 ya esta aplicada; es esperable).
-- ============================================================================

SET NAMES utf8mb4;

-- ---------------------------------------------------------------- 1. base y estado

SELECT '1. base y estado' AS seccion;

SELECT DATABASE() AS esquema_actual, @@version AS version_mysql, @@port AS puerto_interno_del_servidor;

SELECT IF(SUM(TABLE_NAME = 'product_images' AND COLUMN_NAME IN ('public_id', 'secure_url')) = 2
          AND SUM(TABLE_NAME = 'campaigns' AND COLUMN_NAME IN ('cover_public_id', 'cover_secure_url')) = 2,
          'V9_01 YA aplicada',
          IF(SUM(TABLE_NAME = 'product_images' AND COLUMN_NAME IN ('public_id', 'secure_url')) = 0
             AND SUM(TABLE_NAME = 'campaigns' AND COLUMN_NAME IN ('cover_public_id', 'cover_secure_url')) = 0,
             'V9_01 NO aplicada', 'ESTADO PARCIAL')) AS estado_v9_01
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('product_images', 'campaigns');

SELECT IF(COUNT(*) = 0, 'V9_02 NO aplicada', 'V9_02 YA aplicada') AS estado_v9_02
  FROM information_schema.TABLES
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'cloudinary_pending_deletions';

-- ---------------------------------------------------------------- 2. requisitos (BLOQUEO = no aplicar)

SELECT '2. requisitos' AS seccion;

-- V9_02 usa CHECK: MySQL los hace cumplir desde la 8.0.16
SELECT 'MySQL 8.0.16 o superior (CHECK efectivos)' AS control,
       IF(CAST(SUBSTRING_INDEX(@@version, '.', 1) AS UNSIGNED) > 8
          OR (CAST(SUBSTRING_INDEX(@@version, '.', 1) AS UNSIGNED) = 8
              AND (CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(@@version, '.', 2), '.', -1) AS UNSIGNED) > 0
                   OR CAST(SUBSTRING_INDEX(SUBSTRING_INDEX(@@version, '-', 1), '.', -1) AS UNSIGNED) >= 16)),
          'OK', 'BLOQUEO') AS estado;

SELECT 'V8 aplicada (campaigns.send_email_on_publish existe)' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'send_email_on_publish';

SELECT 'product_images.image_path es VARCHAR(500) NOT NULL' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'product_images' AND COLUMN_NAME = 'image_path'
   AND COLUMN_TYPE = 'varchar(500)' AND IS_NULLABLE = 'NO';

SELECT 'campaigns.cover_image_path es VARCHAR(255) NULL' AS control, IF(COUNT(*) = 1, 'OK', 'BLOQUEO') AS estado
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'campaigns' AND COLUMN_NAME = 'cover_image_path'
   AND COLUMN_TYPE = 'varchar(255)' AND IS_NULLABLE = 'YES';

-- Nombres que V9_01 / V9_02 van a crear: no deben existir (si la V9 ya esta aplicada, estas filas lo reflejan)
SELECT 'indices uk_product_images_public_id / uk_campaigns_cover_public_id libres' AS control,
       IF(COUNT(*) = 0, 'OK', 'YA EXISTEN (V9_01 aplicada o conflicto de nombre)') AS estado
  FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA = DATABASE() AND INDEX_NAME IN ('uk_product_images_public_id', 'uk_campaigns_cover_public_id');

-- Los nombres de CHECK son unicos en todo el esquema
SELECT 'restricciones chk_cloudinary_pending_* libres' AS control,
       IF(COUNT(*) = 0, 'OK', 'YA EXISTEN (V9_02 aplicada o conflicto de nombre)') AS estado
  FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME LIKE 'chk\\_cloudinary\\_pending\\_%';

-- ---------------------------------------------------------------- 3. informativo

SELECT '3. conteos (informativo)' AS seccion;

SELECT (SELECT COUNT(*) FROM product_images) AS imagenes_de_productos,
       (SELECT COUNT(DISTINCT product_id) FROM product_images) AS productos_con_imagen,
       (SELECT COUNT(*) FROM campaigns) AS campanas,
       (SELECT COUNT(*) FROM campaigns WHERE cover_image_path IS NOT NULL) AS campanas_con_portada;
