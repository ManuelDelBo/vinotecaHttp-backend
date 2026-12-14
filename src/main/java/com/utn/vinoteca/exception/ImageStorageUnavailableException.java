package com.utn.vinoteca.exception;

/**
 * El servicio de imagenes (Cloudinary) fallo o no responde. Se informa como 502: el pedido del cliente es valido, el
 * problema esta del lado del proveedor. Nunca incluye credenciales ni el detalle interno del proveedor.
 */
public class ImageStorageUnavailableException extends FileStorageException {

    private final String orphanPublicId;

    public ImageStorageUnavailableException(String message, Throwable cause) {
        this(message, cause, null);
    }

    /**
     * @param orphanPublicId identificador con el que se intento subir: si la subida llego a Cloudinary pero la respuesta
     *                       se perdio, el recurso puede existir y hay que eliminarlo (o registrarlo como pendiente)
     */
    public ImageStorageUnavailableException(String message, Throwable cause, String orphanPublicId) {
        super(message, cause);
        this.orphanPublicId = orphanPublicId;
    }

    public String getOrphanPublicId() {
        return orphanPublicId;
    }
}
