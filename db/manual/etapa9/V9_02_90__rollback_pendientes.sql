-- ============================================================================
-- Etapa 9 - Registro persistente de recursos de Cloudinary pendientes de eliminar
-- Archivo : V9_02_90__rollback_pendientes.sql
-- Tipo    : REVERSA DESTRUCTIVA. NO es una reversion inocua. REQUIERE UNA DECISION MANUAL.
--
-- COMO ESTA ENTREGADO, ESTE ARCHIVO NO ELIMINA NADA: el DROP esta comentado. Ejecutarlo completo solo muestra el
-- informe de los registros que se perderian. Para revertir de verdad hay que quitar a mano el comentario de la
-- seccion 2, despues de decidirlo.
--
-- Que se pierde al revertir:
--   * Todos los registros de la tabla. Cada fila sin completar (completed_at NULL) es un recurso que SIGUE EXISTIENDO
--     en Cloudinary y que la aplicacion ya no podra reintentar eliminar: quedaria huerfano en la nube (ocupa espacio
--     y es accesible por su URL) hasta que se lo borre a mano desde el panel de Cloudinary.
--
-- Antes de revertir:
--   1. Desplegar la version de la aplicacion anterior a esta tabla.
--   2. Revisar la seccion 1: si hay pendientes sin completar, exportar la lista (public_id) y eliminar esos recursos en
--      Cloudinary antes de borrar la tabla.
--   3. Backup logico completo y verificado.
--   V9_01 es independiente: no se ve afectada.
-- ============================================================================

-- ---------------------------------------------------------------- 1. informe (solo lectura)

SELECT 'registros que se perderian' AS seccion;

SELECT COUNT(*) AS filas_totales,
       COALESCE(SUM(completed_at IS NULL), 0) AS pendientes_sin_completar,
       COALESCE(SUM(reason = 'DELETE_FAILED' AND completed_at IS NULL), 0) AS eliminaciones_fallidas_pendientes,
       COALESCE(SUM(reason = 'UPLOAD_COMPENSATION_FAILED' AND completed_at IS NULL), 0) AS compensaciones_fallidas_pendientes
  FROM cloudinary_pending_deletions;

SELECT public_id, reason, attempts, created_at, last_attempt_at
  FROM cloudinary_pending_deletions
 WHERE completed_at IS NULL
 ORDER BY created_at;

-- ---------------------------------------------------------------- 2. reversa (COMENTADA a proposito)
-- Quitar el comentario SOLO tras la decision manual descrita arriba.

-- DROP TABLE cloudinary_pending_deletions;
