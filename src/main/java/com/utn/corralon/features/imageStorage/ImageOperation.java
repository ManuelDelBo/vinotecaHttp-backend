package com.utn.corralon.features.imageStorage;

import com.utn.corralon.features.imageStorage.model.ImageRef;
import com.utn.corralon.features.imageStorage.model.StoredImage;
import com.utn.corralon.features.imageStorage.model.ValidatedImage;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * Una operacion con imagenes. El orden de uso es siempre el mismo:
 * <ol>
 *   <li>{@link #store} (FUERA de la transaccion): sube; antes de subir queda anotado en el outbox.</li>
 *   <li>Dentro de la transaccion: guardar las referencias, {@link #confirmUploads()} y {@link #deleteOnCommit}.</li>
 *   <li>Con la transaccion confirmada: {@link #afterCommit()} intenta los borrados ya registrados.</li>
 *   <li>Ante cualquier error: {@link #abort()}.</li>
 * </ol>
 * Ningun paso depende de que el proceso siga vivo: lo que falte queda en el outbox. Nunca se borra algo referenciado.
 * Se crea con {@link ImageStorageGateway#begin()}, una por operacion (no es un bean).
 */
@Slf4j
public final class ImageOperation {

    private final ImageStorageGateway gateway;
    private final List<StoredImage> uploaded = new ArrayList<>();
    private final List<ImageRef> removed = new ArrayList<>();
    private boolean aborted;
    private boolean committed;

    ImageOperation(ImageStorageGateway gateway) {
        this.gateway = gateway;
    }

    /** Sube la imagen. Si falla, lo que haya llegado a Cloudinary ya esta anotado para eliminar. */
    public StoredImage store(ValidatedImage image, String folder) {
        if (aborted || committed) {
            throw new IllegalStateException("La operacion de imagenes ya termino.");
        }

        StoredImage stored = gateway.store(image, folder);
        uploaded.add(stored);
        return stored;
    }

    /** DENTRO de la transaccion que guarda las referencias. Si lanza, la transaccion debe deshacerse. */
    public void confirmUploads() {
        uploaded.stream().map(StoredImage::ref).forEach(gateway::confirmUpload);
    }

    /** DENTRO de la transaccion que quita la referencia: deja el borrado registrado junto con el cambio. */
    public void deleteOnCommit(ImageRef ref) {
        if (ref == null) {
            return;
        }

        gateway.enqueueDeletion(ref);

        removed.add(ref);
    }

    /** Con la transaccion ya confirmada: intenta borrar. Nunca lanza; lo que falle queda para el reintento. */
    public void afterCommit() {
        committed = true;
        removed.forEach(gateway::deleteNow);
        removed.clear();
    }

    /**
     * Deshace las subidas (idempotente). Si la base en realidad llego a confirmar (error ambiguo), las filas del outbox
     * ya estan cerradas y no se borra nada.
     */
    public void abort() {
        if (aborted || committed) {
            return;
        }

        aborted = true;
        removed.clear();

        for (int i = uploaded.size() - 1; i >= 0; i--) {
            gateway.deleteNow(uploaded.get(i).ref());
        }

        uploaded.clear();
    }

    /** Subidas hechas hasta ahora (para pruebas y registros). */
    public List<StoredImage> uploaded() {
        return List.copyOf(uploaded);
    }
}
