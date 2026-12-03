package com.utn.corralon.features.imageStorage.storage;

import com.utn.corralon.features.imageStorage.model.StoredImage;
import com.utn.corralon.features.imageStorage.model.ValidatedImage;

/**
 * Almacenamiento que admite elegir el identificador del recurso ANTES de subirlo: asi se lo anota en el outbox antes de que
 * exista, y la migracion puede usar identificadores deterministas (repetir no duplica).
 */
public interface IdentifiedImageStorage extends ImageStorage {

    /** Identificador nuevo y unico para una subida en esa carpeta. */
    String newPublicId(String folder);

    /** Sube con ese identificador SIN sobrescribir: si ya existe, devuelve el recurso existente. */
    StoredImage storeAs(ValidatedImage image, String publicId);
}
