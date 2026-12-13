package com.utn.vinoteca.features.imageStorage.migration;

import java.util.List;
import java.util.UUID;

/** Datos de la migracion de imagenes locales a Cloudinary. */
public final class MigrationModels {

    private MigrationModels() {
    }

    public enum Mode {
        /** Solo lee: base y archivos. No llama a Cloudinary ni escribe nada. */
        DRY_RUN,
        /** Sube, verifica y actualiza la base. */
        EXECUTE,
        /** Comprueba que las URL ya guardadas respondan. No escribe. */
        VERIFY
    }

    public enum Kind {
        PRODUCT_IMAGE,
        CAMPAIGN_COVER,
        FILE
    }

    public enum Status {
        READY(false),
        MIGRATED(false),
        ALREADY_MIGRATED(false),
        VERIFIED(false),
        ORPHAN_FILE(false),
        MISSING_FILE(true),
        INVALID_FILE(true),
        INVALID_PATH(true),
        UPLOAD_FAILED(true),
        VERIFY_FAILED(true),
        DB_FAILED(true),
        CHANGED(true);

        private final boolean problem;

        Status(boolean problem) {
            this.problem = problem;
        }

        public boolean isProblem() {
            return problem;
        }
    }

    /**
     * Una fila con imagen. {@code ownerId} es el producto (imagenes) o la propia campana (portadas); {@code principal}
     * solo aplica a imagenes de producto.
     */
    public record Row(Long id, UUID externalId, UUID ownerId, boolean principal, String imagePath, String publicId,
                      String secureUrl) {
    }

    public record Result(Kind kind, UUID externalId, UUID ownerId, boolean principal, String imagePath, Status status,
                         String publicId, String secureUrl, long bytes, String detail) {
    }

    /** {@code abortedReason} no nulo: la pasada se corto antes de terminar (se puede volver a ejecutar). */
    public record Report(Mode mode, List<Result> results, String abortedReason) {

        public long count(Status status) {
            return results.stream().filter(result -> result.status() == status).count();
        }

        public boolean hasProblems() {
            return abortedReason != null || results.stream().anyMatch(result -> result.status().isProblem());
        }
    }
}
