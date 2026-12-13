package com.utn.vinoteca.features.imageStorage;

import com.utn.vinoteca.exception.ImageStorageUnavailableException;
import com.utn.vinoteca.features.imageStorage.model.ImageRef;
import com.utn.vinoteca.features.imageStorage.model.StoredImage;
import com.utn.vinoteca.features.imageStorage.model.ValidatedImage;
import com.utn.vinoteca.features.imageStorage.storage.IdentifiedImageStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Cloudinary FALSO en memoria: las pruebas nunca llaman a la nube. Permite forzar fallos. */
public class FakeImageStorage implements IdentifiedImageStorage {

    /** Recursos "vivos" (clave: publicId). */
    public final Map<String, StoredImage> live = Collections.synchronizedMap(new LinkedHashMap<>());
    public final List<ImageRef> deleteCalls = Collections.synchronizedList(new ArrayList<>());
    public int storeCalls;
    /** Numero (desde 1) de la subida que falla; 0 = ninguna. */
    public int failStoreOnCall;
    /** Si la subida que falla igual llego a crear el recurso (respuesta perdida). */
    public boolean failedStoreStillCreatesResource;
    public boolean failAllDeletes;
    /** Simula que el proceso muere durante una eliminacion. */
    public Error crashOnDelete;
    /** Se ejecuta con el public_id, ya creado el recurso y antes de responder (sirve para sincronizar hilos). */
    public Consumer<String> afterStore = publicId -> { };
    private int sequence;
    /** Identificadores unicos entre pruebas: la base de integracion se comparte y public_id es unico. */
    private final String run = java.util.UUID.randomUUID().toString().substring(0, 8);

    @Override
    public StoredImage store(ValidatedImage image, String folder) {
        return storeAs(image, newPublicId(folder));
    }

    @Override
    public synchronized String newPublicId(String folder) {
        sequence++;
        return "vinoteca-dev/" + folder + "/img-" + sequence + "-" + run;
    }

    @Override
    public StoredImage storeAs(ValidatedImage image, String publicId) {
        StoredImage stored = new StoredImage(publicId, publicId, "https://res.cloudinary.com/demo/image/upload/" + publicId);

        synchronized (this) {
            storeCalls++;
            if (storeCalls == failStoreOnCall) {
                if (failedStoreStillCreatesResource) {
                    live.put(publicId, stored);
                }
                throw new ImageStorageUnavailableException("fallo simulado", null, publicId);
            }
            // Como Cloudinary con overwrite=false: repetir el identificador no crea otro recurso.
            live.putIfAbsent(publicId, stored);
        }

        afterStore.accept(publicId);
        return stored;
    }

    public void reset() {
        live.clear();
        deleteCalls.clear();
        storeCalls = 0;
        failStoreOnCall = 0;
        failedStoreStillCreatesResource = false;
        failAllDeletes = false;
        crashOnDelete = null;
        afterStore = publicId -> { };
    }

    @Override
    public void delete(ImageRef ref) {
        deleteCalls.add(ref);

        if (crashOnDelete != null) {
            throw crashOnDelete;
        }

        if (failAllDeletes) {
            throw new ImageStorageUnavailableException("fallo simulado al eliminar", null);
        }

        live.remove(ref.publicId());
    }
}
