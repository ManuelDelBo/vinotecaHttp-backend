package com.utn.corralon.features.imageStorage;

import com.utn.corralon.exception.ImageStorageUnavailableException;
import com.utn.corralon.features.imageStorage.model.ImageRef;
import com.utn.corralon.features.imageStorage.model.StoredImage;
import com.utn.corralon.features.imageStorage.model.ValidatedImage;
import com.utn.corralon.features.imageStorage.pending.DeletionOutbox;
import com.utn.corralon.features.imageStorage.storage.IdentifiedImageStorage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Punto unico por el que se guardan y borran imagenes (en Cloudinary). Cada subida y cada borrado quedan registrados en el
 * outbox, y todo borrado comprueba antes que nada siga usando el recurso.
 */
@Component
@Slf4j
public class ImageStorageGateway {

    static final String IN_USE = "EN USO por un producto o campana: no se elimina. Revisar a mano.";
    static final String DELETE_FAILED = "Cloudinary no pudo eliminar el recurso.";

    public enum Outcome {
        DELETED,
        IN_USE,
        FAILED
    }

    private final IdentifiedImageStorage storage;
    private final DeletionOutbox outbox;

    public ImageStorageGateway(IdentifiedImageStorage storage, DeletionOutbox outbox) {
        this.storage = storage;
        this.outbox = outbox;
    }

    /** Empieza una operacion (alta, reemplazo o baja de imagenes). */
    public ImageOperation begin() {
        return new ImageOperation(this);
    }

    /**
     * Elimina un recurso cuya fila del outbox ya esta reservada con ese numero de intento, y deja la fila como
     * corresponda. Lo usan el intento inmediato, el reintento programado y la herramienta de migracion.
     */
    public Outcome deleteClaimed(String publicId, int attempt) {
        if (outbox.isReferenced(publicId)) {
            outbox.markFailed(publicId, attempt, IN_USE);
            log.error("Cloudinary: el pendiente publicId={} esta EN USO; no se elimina", publicId);
            return Outcome.IN_USE;
        }

        try {
            storage.delete(new ImageRef(publicId));
        } catch (RuntimeException ex) {
            outbox.markFailed(publicId, attempt, DELETE_FAILED + " (" + ex.getClass().getSimpleName() + ")");
            log.warn("Cloudinary: fallo el intento {} de eliminar publicId={}", attempt, publicId);
            return Outcome.FAILED;
        }

        outbox.markDeleted(publicId, attempt);
        return Outcome.DELETED;
    }

    StoredImage store(ValidatedImage image, String folder) {
        String publicId = storage.newPublicId(folder);

        // Anotado y confirmado ANTES de subir: pase lo que pase despues, el recurso no queda sin registro.
        if (!outbox.reserveUpload(publicId)) {
            throw new ImageStorageUnavailableException("No se pudo preparar la subida de la imagen.", null);
        }

        return storage.storeAs(image, publicId);
    }

    void confirmUpload(ImageRef ref) {
        if (!outbox.confirmUpload(ref.publicId())) {
            throw new ImageStorageUnavailableException(
                    "La subida de la imagen tardo demasiado y se descarto. Reintenta.", null);
        }
    }

    void enqueueDeletion(ImageRef ref) {
        outbox.enqueueDeletion(ref.publicId());
    }

    /**
     * Intento inmediato (despues del commit o al deshacer). Nunca lanza una RuntimeException. Dentro de una transaccion no
     * intenta nada: todavia no se sabe que quedara confirmado.
     */
    void deleteNow(ImageRef ref) {
        try {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                return;
            }

            if (outbox.claimFirstAttempt(ref.publicId())) {
                deleteClaimed(ref.publicId(), 1);
            }
        } catch (RuntimeException ex) {
            // El cambio ya esta resuelto: el borrado sigue anotado en el outbox.
            log.warn("No se pudo eliminar la imagen {} ({})", ref.publicId(), ex.getClass().getSimpleName());
        }
    }
}
