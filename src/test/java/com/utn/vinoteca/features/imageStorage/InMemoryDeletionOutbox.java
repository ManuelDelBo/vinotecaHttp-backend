package com.utn.vinoteca.features.imageStorage;

import com.utn.vinoteca.features.imageStorage.model.PendingReason;
import com.utn.vinoteca.features.imageStorage.pending.DeletionOutbox;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Outbox en memoria para las pruebas unitarias (sin transacciones: la atomicidad se prueba con MySQL real en
 * ImageOutboxIntegrationTest).
 */
public class InMemoryDeletionOutbox implements DeletionOutbox {

    public static final class Row {
        public PendingReason reason;
        public int attempts;
        public boolean completed;
        public String error;
    }

    public final Map<String, Row> rows = new LinkedHashMap<>();
    /** Identificadores o rutas que "usa" algun producto o campana. */
    public final Set<String> referenced = new HashSet<>();
    public boolean failOnReserve;
    public boolean failOnClaim;
    public boolean failOnEnqueue;

    /** public_id de las filas abiertas, es decir, lo que todavia hay que eliminar. */
    public List<String> open() {
        return rows.entrySet().stream().filter(entry -> !entry.getValue().completed).map(Map.Entry::getKey).toList();
    }

    @Override
    public boolean reserveUpload(String publicId) {
        if (failOnReserve) {
            throw new IllegalStateException("outbox caido");
        }
        Row row = rows.get(publicId);
        if (row != null && !row.completed && row.attempts > 0) {
            return false;
        }
        open(publicId, PendingReason.UPLOAD_COMPENSATION_FAILED);
        return true;
    }

    @Override
    public boolean confirmUpload(String publicId) {
        Row row = rows.get(publicId);
        if (row == null || row.completed || row.attempts > 0) {
            return false;
        }
        row.completed = true;
        referenced.add(publicId);
        return true;
    }

    @Override
    public void enqueueDeletion(String publicId) {
        if (failOnEnqueue) {
            throw new IllegalStateException("outbox caido");
        }
        referenced.remove(publicId);
        open(publicId, PendingReason.DELETE_FAILED);
    }

    @Override
    public boolean claimFirstAttempt(String publicId) {
        if (failOnClaim) {
            throw new IllegalStateException("outbox caido");
        }
        Row row = rows.get(publicId);
        if (row == null || row.completed || row.attempts > 0) {
            return false;
        }
        row.attempts = 1;
        return true;
    }

    @Override
    public boolean isReferenced(String publicIdOrPath) {
        return referenced.contains(publicIdOrPath);
    }

    @Override
    public void markDeleted(String publicId, int attempt) {
        Row row = rows.get(publicId);
        if (row != null && row.attempts == attempt) {
            row.completed = true;
            row.error = null;
        }
    }

    @Override
    public void markFailed(String publicId, int attempt, String error) {
        Row row = rows.get(publicId);
        if (row != null && row.attempts == attempt && !row.completed) {
            row.error = error;
        }
    }

    private void open(String publicId, PendingReason reason) {
        Row row = new Row();
        row.reason = reason;
        rows.put(publicId, row);
    }
}
