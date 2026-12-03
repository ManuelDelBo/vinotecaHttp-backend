-- ============================================================================
-- Etapa 9 - Registro persistente de recursos de Cloudinary pendientes de eliminar
-- Archivo : V9_02__cloudinary_pending_deletions.sql
-- Version : 1.0 (aplicada en la base de desarrollo el 2026-12-03, tras ensayo en una base descartable)
-- Motor   : MySQL 8.0 (8.0.16 o superior: los CHECK se hacen cumplir desde esa version)
-- Tipo    : DDL aditivo: 1 tabla nueva. No modifica ninguna fila ni tabla existente. Es independiente de V9_01
--           (no tiene claves foraneas): puede aplicarse antes, despues o sin ella.
--
-- Guarda dos casos para poder reintentar la eliminacion mas tarde:
--   DELETE_FAILED               La base confirmo el cambio pero Cloudinary no pudo eliminar el recurso viejo
--                               (imagen eliminada o reemplazada).
--   UPLOAD_COMPENSATION_FAILED  Una subida se deshizo (fallo una imagen del lote o la base) y Cloudinary no pudo
--                               eliminar el recurso recien creado.
-- Una fila con completed_at NULL esta pendiente; al eliminarse el recurso se completa completed_at.
--
-- Columnas NOT NULL: es una tabla nueva, y estos datos son obligatorios para que el reintento funcione
-- (public_id, reason, attempts, created_at). Las columnas nuevas de tablas existentes (V9_01) si admiten NULL.
--
-- Decisiones de diseno:
--   * public_id usa la colacion binaria (utf8mb4_bin): Cloudinary distingue mayusculas de minusculas.
--   * UNIQUE (public_id): un recurso se registra una sola vez; la aplicacion debe reutilizar la fila si vuelve a fallar.
--   * Las fechas las calcula la aplicacion (hora de Argentina, guardada tal cual); no se usa CURRENT_TIMESTAMP de MySQL.
--   * resource_type no se guarda: todos los recursos son imagenes (resource_type=image por defecto del SDK).
--
-- Requiere: V9_00 sin 'BLOQUEO' y backup logico verificado.
-- Rollback: V9_02_90__rollback_pendientes.sql (decision manual; se pierden los pendientes registrados).
-- Script de ejecucion UNICA.
-- ============================================================================

CREATE TABLE cloudinary_pending_deletions (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    public_id       VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    reason          VARCHAR(30)  NOT NULL,
    attempts        INT          NOT NULL DEFAULT 0,
    last_error      VARCHAR(500) NULL,
    created_at      DATETIME(6)  NOT NULL,
    last_attempt_at DATETIME(6)  NULL,
    completed_at    DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cloudinary_pending_public_id (public_id),
    KEY idx_cloudinary_pending_open (completed_at, created_at),
    CONSTRAINT chk_cloudinary_pending_reason CHECK (reason IN ('DELETE_FAILED', 'UPLOAD_COMPENSATION_FAILED')),
    CONSTRAINT chk_cloudinary_pending_attempts CHECK (attempts >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;
