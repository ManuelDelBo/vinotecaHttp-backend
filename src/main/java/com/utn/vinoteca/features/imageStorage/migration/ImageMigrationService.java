package com.utn.vinoteca.features.imageStorage.migration;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.features.imageStorage.ImageStorageGateway;
import com.utn.vinoteca.features.imageStorage.model.StoredImage;
import com.utn.vinoteca.features.imageStorage.model.ValidatedImage;
import com.utn.vinoteca.features.imageStorage.pending.DeletionOutbox;
import com.utn.vinoteca.features.imageStorage.storage.IdentifiedImageStorage;
import com.utn.vinoteca.features.productImage.service.ImageFileSupport;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.utn.vinoteca.features.imageStorage.migration.MigrationModels.*;

/**
 * Migra las imagenes locales a Cloudinary. Es segura de repetir y de interrumpir:
 * <ul>
 *   <li>solo procesa filas sin public_id, asi que volver a ejecutarla continua donde quedo;</li>
 *   <li>el identificador es determinista (registro + huella del contenido) y no sobrescribe: un reintento reutiliza el
 *       recurso ya subido en lugar de duplicarlo;</li>
 *   <li>la base se actualiza solo despues de verificar la URL, y solo si la fila sigue como se leyo;</li>
 *   <li>cada subida se anota antes en el outbox y se cierra en la misma transaccion que la enlaza: lo que no llegue a
 *       enlazarse lo elimina el reintento de pendientes;</li>
 *   <li>nunca borra ni mueve archivos locales ni cambia image_path (quedan como respaldo).</li>
 * </ul>
 * No es un bean de la aplicacion: la crea {@link ImageMigrationApplication}.
 */
public class ImageMigrationService {

    static final int MAX_CONSECUTIVE_UPLOAD_FAILURES = 5;

    private final ImageMigrationRepository repository;
    private final ImageFileSupport imageFiles;
    private final Path uploadRoot;
    private final String rootFolder;
    private final IdentifiedImageStorage target;
    private final ImageUrlVerifier verifier;
    private final ImageStorageGateway gateway;
    private final DeletionOutbox outbox;
    private final TransactionTemplate transaction;

    /** @param target destino de las subidas; puede ser nulo en DRY_RUN y VERIFY. */
    public ImageMigrationService(ImageMigrationRepository repository, ImageFileSupport imageFiles, Path uploadRoot,
                                 String rootFolder, IdentifiedImageStorage target, ImageUrlVerifier verifier,
                                 ImageStorageGateway gateway, DeletionOutbox outbox,
                                 PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.imageFiles = imageFiles;
        this.uploadRoot = uploadRoot.toAbsolutePath().normalize();
        this.rootFolder = rootFolder;
        this.target = target;
        this.verifier = verifier;
        this.gateway = gateway;
        this.outbox = outbox;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * @param limit maximo de imagenes a subir en esta pasada (0 = todas); solo aplica a EXECUTE
     * @param sink  recibe cada resultado apenas se produce (para que el informe sobreviva a una interrupcion)
     */
    public Report run(Mode mode, int limit, Consumer<Result> sink) {
        if (mode == Mode.EXECUTE && target == null) {
            throw new IllegalStateException("La migracion necesita las credenciales de Cloudinary.");
        }

        List<Result> results = new ArrayList<>();
        Consumer<Result> record = result -> {
            results.add(result);
            sink.accept(result);
        };

        List<Item> items = Stream.concat(
                        repository.productImages().stream().map(row -> new Item(Kind.PRODUCT_IMAGE, row)),
                        repository.campaignCovers().stream().map(row -> new Item(Kind.CAMPAIGN_COVER, row)))
                .toList();

        int attempted = 0;
        int consecutiveFailures = 0;

        for (Item item : items) {
            Row row = item.row();

            if (mode == Mode.VERIFY) {
                if (row.publicId() != null) {
                    ImageUrlVerifier.Check check = verifier.verify(row.secureUrl(), -1);
                    record.accept(item.result(check.ok() ? Status.VERIFIED : Status.VERIFY_FAILED, row.publicId(),
                            row.secureUrl(), -1, check.detail()));
                }
                continue;
            }

            if (row.publicId() != null) {
                record.accept(item.result(Status.ALREADY_MIGRATED, row.publicId(), row.secureUrl(), -1, "Ya tiene public_id"));
                continue;
            }

            Source source = read(item);
            if (source.problem() != null) {
                record.accept(item.result(source.problem(), null, null, -1, source.detail()));
                continue;
            }

            String publicId = publicIdFor(item, source.image());
            long bytes = source.image().content().length;

            if (mode == Mode.DRY_RUN) {
                record.accept(item.result(Status.READY, publicId, null, bytes, "Se subiria"));
                continue;
            }

            if (limit > 0 && attempted >= limit) {
                break;
            }
            attempted++;

            StoredImage stored;
            try {
                if (!outbox.reserveUpload(publicId)) {
                    record.accept(item.result(Status.UPLOAD_FAILED, publicId, null, bytes,
                            "El recurso se esta eliminando: volver a ejecutar en unos minutos."));
                    continue;
                }
                stored = target.storeAs(source.image(), publicId);
            } catch (RuntimeException ex) {
                record.accept(item.result(Status.UPLOAD_FAILED, publicId, null, bytes,
                        "Fallo la subida (" + ex.getClass().getSimpleName() + "). Se puede reintentar sin duplicar."));

                if (++consecutiveFailures >= MAX_CONSECUTIVE_UPLOAD_FAILURES) {
                    return new Report(mode, results, "Se detuvo tras " + consecutiveFailures + " subidas fallidas seguidas.");
                }
                continue;
            }
            consecutiveFailures = 0;

            record.accept(link(item, stored, bytes));
        }

        if (mode == Mode.DRY_RUN) {
            orphanFiles(items).forEach(path -> record.accept(new Result(Kind.FILE, null, null, false, path,
                    Status.ORPHAN_FILE, null, null, -1, "Archivo sin ningun registro en la base: no se migra")));
        }

        return new Report(mode, results, null);
    }

    private Result link(Item item, StoredImage stored, long bytes) {
        Row row = item.row();
        ImageUrlVerifier.Check check = verifier.verify(stored.secureUrl(), bytes);

        if (!check.ok()) {
            // No se toca la base ni se borra el recurso: el reintento reutiliza el mismo identificador.
            return item.result(Status.VERIFY_FAILED, stored.publicId(), stored.secureUrl(), bytes, check.detail());
        }

        int updated;
        try {
            updated = transaction.execute(status -> {
                int rows = item.kind() == Kind.PRODUCT_IMAGE
                        ? repository.linkProductImage(row.id(), row.imagePath(), stored.publicId(), stored.secureUrl())
                        : repository.linkCampaignCover(row.id(), row.imagePath(), stored.publicId(), stored.secureUrl());

                if (rows == 1 && !outbox.confirmUpload(stored.publicId())) {
                    throw new IllegalStateException("El recurso ya se estaba eliminando.");
                }
                return rows;
            });
        } catch (RuntimeException ex) {
            return item.result(Status.DB_FAILED, stored.publicId(), stored.secureUrl(), bytes,
                    "No se pudo guardar (" + ex.getClass().getSimpleName() + "). El reintento reutiliza el recurso.");
        }

        if (updated == 1) {
            return item.result(Status.MIGRATED, stored.publicId(), stored.secureUrl(), bytes, check.detail());
        }

        // La fila cambio o se elimino mientras se subia.
        return item.result(Status.CHANGED, stored.publicId(), stored.secureUrl(), bytes, discardIfUnused(stored.publicId()));
    }

    private String discardIfUnused(String publicId) {
        if (outbox.isReferenced(publicId)) {
            return "El registro cambio; el recurso esta en uso y se conserva.";
        }

        if (outbox.claimFirstAttempt(publicId)
                && gateway.deleteClaimed(publicId, 1) == ImageStorageGateway.Outcome.DELETED) {
            return "El registro cambio durante la migracion; el recurso subido se elimino.";
        }

        return "El registro cambio y el recurso quedo pendiente de eliminar.";
    }

    private Source read(Item item) {
        String relative = item.row().imagePath();
        Path file;

        try {
            file = relative == null || relative.isBlank() ? null : uploadRoot.resolve(relative.replace("\\", "/")).normalize();
        } catch (InvalidPathException ex) {
            file = null;
        }

        if (file == null || !file.startsWith(uploadRoot)) {
            return new Source(null, Status.INVALID_PATH, "Ruta vacia o fuera de la carpeta de subidas");
        }

        if (!Files.isRegularFile(file)) {
            return new Source(null, Status.MISSING_FILE, "No existe el archivo");
        }

        try {
            if (Files.size(file) > ImageFileSupport.MAX_FILE_SIZE_BYTES) {
                return new Source(null, Status.INVALID_FILE, "Supera los 5 MB");
            }

            return new Source(imageFiles.validateContent(Files.readAllBytes(file)), null, null);
        } catch (BadRequestException ex) {
            return new Source(null, Status.INVALID_FILE, ex.getMessage());
        } catch (IOException ex) {
            return new Source(null, Status.INVALID_FILE, "No se pudo leer (" + ex.getClass().getSimpleName() + ")");
        }
    }

    private String publicIdFor(Item item, ValidatedImage image) {
        String folder = item.kind() == Kind.PRODUCT_IMAGE ? "products" : "campaigns";
        return rootFolder + "/" + folder + "/" + item.row().externalId() + "-" + fingerprint(image.content());
    }

    static String fingerprint(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)).substring(0, 12);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private List<String> orphanFiles(List<Item> items) {
        Set<Path> referenced = new HashSet<>();
        items.forEach(item -> {
            String path = item.row().imagePath();
            if (path != null) {
                try {
                    referenced.add(uploadRoot.resolve(path.replace("\\", "/")).normalize());
                } catch (InvalidPathException ignored) {
                    // Ya informado como INVALID_PATH.
                }
            }
        });

        List<String> orphans = new ArrayList<>();

        for (String folder : List.of("products", "campaigns")) {
            Path directory = uploadRoot.resolve(folder);
            if (!Files.isDirectory(directory)) {
                continue;
            }

            try (Stream<Path> files = Files.list(directory)) {
                files.filter(Files::isRegularFile)
                        .filter(file -> !file.getFileName().toString().startsWith("."))
                        .filter(file -> !referenced.contains(file))
                        .sorted()
                        .forEach(file -> orphans.add(uploadRoot.relativize(file).toString().replace('\\', '/')));
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }

        return orphans;
    }

    private record Item(Kind kind, Row row) {

        Result result(Status status, String publicId, String secureUrl, long bytes, String detail) {
            return new Result(kind, row.externalId(), row.ownerId(), row.principal(), row.imagePath(), status, publicId,
                    secureUrl, bytes, detail);
        }
    }

    private record Source(ValidatedImage image, Status problem, String detail) {
    }
}
