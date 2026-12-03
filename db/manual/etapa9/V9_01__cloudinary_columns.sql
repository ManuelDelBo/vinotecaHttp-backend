-- ============================================================================
-- Etapa 9 - Imagenes en Cloudinary (columnas nuevas)
-- Archivo : V9_01__cloudinary_columns.sql
-- Version : 1.0 (aplicada en la base de desarrollo el 2026-12-03, tras ensayo en una base descartable)
-- Motor   : MySQL 8.0
-- Tipo    : DDL aditivo: 4 columnas NULL y 2 indices unicos. No modifica ninguna fila existente.
--           Las columnas actuales (image_path, cover_image_path) se conservan como respaldo y no se tocan.
--
-- Requiere:
--   - Los scripts de db/manual/etapa2 a etapa8 ya aplicados y V9_00 sin 'BLOQUEO'.
--   - Backup logico completo verificado.
--   - Aplicarlo ANTES de desplegar la version de la aplicacion que declara estos campos: la aplicacion arranca con
--     ddl-auto=validate y no inicia si faltan.
--
-- Cambios:
--   product_images.public_id          Identificador publico del recurso en Cloudinary (hasta 255 caracteres).
--   product_images.secure_url         URL https del recurso.
--   campaigns.cover_public_id         Idem, para la portada de la campana.
--   campaigns.cover_secure_url        Idem.
--   Todas admiten NULL: las imagenes existentes quedan sin valor hasta migrarse con scripts/migrate-images.ps1.
--   La aplicacion actual solo muestra imagenes con secure_url: en una base con datos hay que migrar despues de aplicar.
--
-- Decisiones de diseno:
--   * Los identificadores publicos usan la colacion binaria (utf8mb4_bin): Cloudinary distingue mayusculas de minusculas,
--     y la colacion por defecto de las tablas (utf8mb4_0900_ai_ci) no las distingue, asi que dos recursos distintos
--     podrian chocar en el indice unico. Las URL conservan la colacion de la tabla (no se comparan ni se indexan).
--   * Los indices UNIQUE admiten varios NULL en MySQL (InnoDB): no molestan mientras las imagenes no se migren.
--     Evitan que dos registros apunten al mismo recurso de Cloudinary. 255 caracteres * 4 bytes = 1020 bytes, por
--     debajo del limite de 3072 bytes de una clave InnoDB.
--   * product_images.image_path sigue siendo NOT NULL: lo que se escriba ahi para una imagen nueva se decide en la
--     implementacion (ver README).
--
-- Cada ALTER TABLE confirma por si solo (DDL de MySQL); no hay transaccion entre los dos. Si el segundo fallara, el
-- primero queda aplicado: ver V9_01_90__rollback_columnas.sql (decision manual, elimina informacion).
-- Script de ejecucion UNICA.
-- ============================================================================

ALTER TABLE product_images
    ADD COLUMN public_id  VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL AFTER image_path,
    ADD COLUMN secure_url VARCHAR(1000) NULL AFTER public_id,
    ADD UNIQUE KEY uk_product_images_public_id (public_id);

ALTER TABLE campaigns
    ADD COLUMN cover_public_id  VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL AFTER cover_image_path,
    ADD COLUMN cover_secure_url VARCHAR(1000) NULL AFTER cover_public_id,
    ADD UNIQUE KEY uk_campaigns_cover_public_id (cover_public_id);
