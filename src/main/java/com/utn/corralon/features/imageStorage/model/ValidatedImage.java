package com.utn.corralon.features.imageStorage.model;

/**
 * Imagen que ya paso la validacion (tamano, tipo declarado, extension y firma real del contenido). {@code extension}
 * sale de la firma real, no del nombre que mando el cliente.
 */
public record ValidatedImage(byte[] content, String extension) {

    public String contentType() {
        return switch (extension) {
            case "png" -> "image/png";
            case "webp" -> "image/webp";
            default -> "image/jpeg";
        };
    }

    @Override
    public String toString() {
        return "ValidatedImage[" + extension + ", " + content.length + " bytes]";
    }
}
