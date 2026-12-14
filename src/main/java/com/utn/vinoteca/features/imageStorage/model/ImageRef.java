package com.utn.vinoteca.features.imageStorage.model;

/** Referencia a un recurso guardado en Cloudinary (lo que hay que conocer para borrarlo). */
public record ImageRef(String publicId) {

    /** Referencia de un valor guardado: sin identificador no hay nada que borrar (nulo). */
    public static ImageRef ofNullable(String publicId) {
        return publicId == null || publicId.isBlank() ? null : new ImageRef(publicId);
    }
}
