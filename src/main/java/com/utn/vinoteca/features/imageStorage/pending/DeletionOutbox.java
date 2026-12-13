package com.utn.vinoteca.features.imageStorage.pending;

/**
 * Outbox de recursos de Cloudinary (tabla cloudinary_pending_deletions). Una fila ABIERTA ({@code completed_at} nulo)
 * significa «este recurso hay que eliminarlo, salvo que algo todavia lo use».
 * <ul>
 *   <li><b>Antes de subir</b> se abre una fila propia y confirmada ({@link #reserveUpload}); guardar la referencia la
 *       cierra en la MISMA transaccion ({@link #confirmUpload}). Si la subida o la base fallan, o el proceso muere, la
 *       fila queda abierta y el reintento elimina el recurso.</li>
 *   <li><b>Al quitar una referencia</b> se abre la fila en la MISMA transaccion que la quita
 *       ({@link #enqueueDeletion}): no puede confirmarse el cambio sin quedar registrado el borrado.</li>
 * </ul>
 * Motivos (los admitidos por el CHECK de la V9_02): {@code UPLOAD_COMPENSATION_FAILED} = subida todavia sin referencia;
 * {@code DELETE_FAILED} = referencia quitada, borrado pendiente.
 */
public interface DeletionOutbox {

    /**
     * Anota (en transaccion propia) que se va a subir ese recurso.
     *
     * @return {@code false} si en este momento se lo esta eliminando: no hay que subirlo todavia
     */
    boolean reserveUpload(String publicId);

    /**
     * Cierra la anotacion de la subida dentro de la transaccion que guarda la referencia.
     *
     * @return {@code false} si ya se empezo a eliminar el recurso: la transaccion NO debe guardar la referencia
     */
    boolean confirmUpload(String publicId);

    /** Registra el borrado dentro de la transaccion que quita la referencia (exige una transaccion activa). */
    void enqueueDeletion(String publicId);

    /** Reserva para borrar ya una fila abierta que nadie intento todavia. {@code false}: la procesa otro o esta cerrada. */
    boolean claimFirstAttempt(String publicId);

    /** Algun producto o campana apunta a ese identificador o ruta (consulta en transaccion propia). */
    boolean isReferenced(String publicIdOrPath);

    /** El recurso ya no existe: cierra la fila reservada con ese numero de intento. */
    void markDeleted(String publicId, int attempt);

    /** Deja la fila abierta y anota por que (texto propio, sin credenciales). */
    void markFailed(String publicId, int attempt, String error);
}
