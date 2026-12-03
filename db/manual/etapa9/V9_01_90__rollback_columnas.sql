-- ============================================================================
-- Etapa 9 - Imagenes en Cloudinary (columnas nuevas)
-- Archivo : V9_01_90__rollback_columnas.sql
-- Tipo    : REVERSA DESTRUCTIVA. NO es una reversion inocua. REQUIERE UNA DECISION MANUAL.
--
-- COMO ESTA ENTREGADO, ESTE ARCHIVO NO ELIMINA NADA: la parte destructiva esta comentada. Ejecutarlo completo solo
-- muestra el informe de lo que se perderia. Para revertir de verdad hay que quitar a mano los comentarios de la
-- seccion 2, despues de decidirlo.
--
-- Que se pierde al revertir:
--   * product_images.public_id y secure_url, y campaigns.cover_public_id y cover_secure_url: es la UNICA referencia
--     a los recursos que ya estan en Cloudinary. Sin ella, esos recursos quedan huerfanos en la nube (siguen
--     ocupando espacio y no hay forma de borrarlos desde la aplicacion) y las imagenes subidas a Cloudinary
--     despues de la V9 dejan de poder mostrarse.
--   * La aplicacion actual ya no lee archivos locales: revertir exige volver a una version anterior y restaurar la
--     antigua carpeta uploads/, y aun asi las imagenes subidas despues de la migracion no tienen archivo.
--
-- Antes de revertir:
--   1. Desplegar la version de la aplicacion anterior a la V9 (la actual no arranca sin estas columnas).
--   2. Confirmar la salida de la seccion 1 y decidir que hacer con los recursos de Cloudinary listados.
--   3. Backup logico completo y verificado, y una exportacion de (id, image_path, public_id, secure_url) de
--      product_images y de (id, cover_image_path, cover_public_id, cover_secure_url) de campaigns.
--   4. Si se aplico V9_02, no hace falta tocarla: es independiente (V9_02_90__rollback_pendientes.sql).
-- ============================================================================

-- ---------------------------------------------------------------- 1. informe (solo lectura)

SELECT 'filas que perderian su referencia a Cloudinary' AS seccion;

SELECT (SELECT COUNT(*) FROM product_images WHERE public_id IS NOT NULL) AS imagenes_de_productos_en_cloudinary,
       (SELECT COUNT(*) FROM campaigns WHERE cover_public_id IS NOT NULL) AS portadas_en_cloudinary;

-- ---------------------------------------------------------------- 2. reversa (COMENTADA a proposito)
-- Quitar los comentarios SOLO tras la decision manual descrita arriba.

-- ALTER TABLE product_images
--     DROP INDEX uk_product_images_public_id,
--     DROP COLUMN secure_url,
--     DROP COLUMN public_id;
--
-- ALTER TABLE campaigns
--     DROP INDEX uk_campaigns_cover_public_id,
--     DROP COLUMN cover_secure_url,
--     DROP COLUMN cover_public_id;
