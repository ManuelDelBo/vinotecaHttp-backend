package com.utn.corralon.features.imageStorage.storage;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.utn.corralon.exception.ImageStorageUnavailableException;
import com.utn.corralon.features.imageStorage.config.CloudinaryProperties;
import com.utn.corralon.features.imageStorage.model.ImageRef;
import com.utn.corralon.features.imageStorage.model.StoredImage;
import com.utn.corralon.features.imageStorage.model.ValidatedImage;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.UUID;

/**
 * Guarda las imagenes en Cloudinary desde el backend (Angular nunca habla con Cloudinary). El identificador publico lo
 * genera esta clase ({@code <carpeta>/<products|campaigns>/<uuid>}), asi que aun si la respuesta se pierde se sabe que
 * recurso pudo haberse creado y se lo puede eliminar. No se crean beans de esta clase sin credenciales completas.
 */
@Slf4j
public class CloudinaryImageStorage implements IdentifiedImageStorage {

    private static final String STORE_FAILED = "No se pudo guardar la imagen en el servicio de imagenes. Reintenta en unos minutos.";
    private static final String DELETE_FAILED = "No se pudo eliminar la imagen del servicio de imagenes.";

    private final Cloudinary cloudinary;
    private final CloudinaryProperties properties;

    public CloudinaryImageStorage(Cloudinary cloudinary, CloudinaryProperties properties) {
        this.cloudinary = cloudinary;
        this.properties = properties;
    }

    @Override
    public StoredImage store(ValidatedImage image, String folder) {
        return storeAs(image, newPublicId(folder));
    }

    @Override
    public String newPublicId(String folder) {
        return properties.folder() + "/" + folder + "/" + UUID.randomUUID();
    }

    @Override
    public StoredImage storeAs(ValidatedImage image, String publicId) {
        Map<?, ?> result;
        try {
            result = cloudinary.uploader().upload(image.content(), ObjectUtils.asMap(
                    "public_id", publicId,
                    "resource_type", "image",
                    "type", "upload",
                    "overwrite", false,
                    "unique_filename", false,
                    "use_filename", false));
        } catch (Exception ex) {
            // La subida pudo llegar a Cloudinary aunque la respuesta se haya perdido: se informa el identificador.
            log.error("Cloudinary: fallo la subida de {} ({})", publicId, describe(ex));
            throw new ImageStorageUnavailableException(STORE_FAILED, null, publicId);
        }

        String returnedId = text(result, "public_id");
        String secureUrl = text(result, "secure_url");

        if (returnedId == null || !returnedId.equals(publicId) || secureUrl == null || !secureUrl.startsWith("https://")) {
            log.error("Cloudinary: respuesta de subida invalida para {}", publicId);
            // El recurso puede haberse creado: se pide eliminarlo (el identificador es el generado aca).
            throw new ImageStorageUnavailableException(STORE_FAILED, null, publicId);
        }

        return new StoredImage(publicId, publicId, secureUrl);
    }

    @Override
    public void delete(ImageRef ref) {
        if (ref == null || ref.publicId() == null || ref.publicId().isBlank()) {
            return;
        }

        Map<?, ?> result;
        try {
            result = cloudinary.uploader().destroy(ref.publicId(), ObjectUtils.asMap(
                    "resource_type", "image",
                    "type", "upload",
                    "invalidate", true));
        } catch (Exception ex) {
            log.error("Cloudinary: fallo la eliminacion de {} ({})", ref.publicId(), describe(ex));
            throw new ImageStorageUnavailableException(DELETE_FAILED, null);
        }

        String outcome = text(result, "result");

        // "not found": ya no existe, el resultado buscado es el mismo.
        if (!"ok".equals(outcome) && !"not found".equals(outcome)) {
            log.error("Cloudinary: eliminacion de {} rechazada (resultado '{}')", ref.publicId(), outcome);
            throw new ImageStorageUnavailableException(DELETE_FAILED, null);
        }
    }

    private static String text(Map<?, ?> map, String key) {
        Object value = map == null ? null : map.get(key);
        return value == null ? null : value.toString();
    }

    /** Clase de la excepcion y mensaje sin la clave ni el secreto (el SDK puede incluirlos en sus mensajes). */
    private String describe(Exception ex) {
        String message = String.valueOf(ex.getMessage());

        for (String secret : new String[]{properties.apiKey(), properties.apiSecret()}) {
            if (!secret.isEmpty()) {
                message = message.replace(secret, "***");
            }
        }

        return ex.getClass().getSimpleName() + ": " + message;
    }
}
