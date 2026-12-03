package com.utn.corralon.features.imageStorage.model;

/** Por que un recurso de Cloudinary quedo pendiente de eliminar (valores de cloudinary_pending_deletions.reason). */
public enum PendingReason {
    /** La base confirmo el cambio pero Cloudinary no pudo eliminar el recurso viejo. */
    DELETE_FAILED,
    /** Una subida se deshizo y Cloudinary no pudo eliminar el recurso recien creado. */
    UPLOAD_COMPENSATION_FAILED
}
