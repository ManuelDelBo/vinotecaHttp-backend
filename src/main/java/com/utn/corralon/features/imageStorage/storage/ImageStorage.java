package com.utn.corralon.features.imageStorage.storage;

import com.utn.corralon.features.imageStorage.model.ImageRef;
import com.utn.corralon.features.imageStorage.model.StoredImage;
import com.utn.corralon.features.imageStorage.model.ValidatedImage;

/**
 * Donde viven fisicamente las imagenes. No valida (eso lo hace ImageFileSupport antes de llamar) ni toca la base:
 * solo guarda y borra. Las implementaciones lanzan ImageStorageUnavailableException si no pueden hacerlo.
 */
public interface ImageStorage {

    /** @param folder subcarpeta logica: "products" o "campaigns" */
    StoredImage store(ValidatedImage image, String folder);

    /** Borrar algo que ya no existe es un exito (el resultado deseado es el mismo). */
    void delete(ImageRef ref);
}
