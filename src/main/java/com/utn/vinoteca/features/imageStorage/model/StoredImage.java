package com.utn.vinoteca.features.imageStorage.model;

/**
 * Resultado de guardar una imagen en Cloudinary.
 *
 * @param imagePath valor para la columna image_path / cover_image_path: el propio {@code publicId} (en las imagenes
 *                  migradas esas columnas conservan la ruta del archivo original)
 * @param publicId  identificador del recurso en Cloudinary
 * @param secureUrl URL https del recurso
 */
public record StoredImage(String imagePath, String publicId, String secureUrl) {

    public ImageRef ref() {
        return new ImageRef(publicId);
    }
}
