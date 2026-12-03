package com.utn.corralon.features.imageStorage.pending;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.imageStorage.model.PendingReason;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.function.Supplier;

/** Outbox en MySQL. Cada escritura es una sentencia atomica; las fechas son hora de Argentina. */
@Component
public class JpaDeletionOutbox implements DeletionOutbox {

    static final String LINKED = "ENLAZADO: el recurso quedo en uso, no requiere eliminacion.";
    /** Un recurso reservado para borrar hace menos que esto puede estar borrandose ahora mismo. */
    static final int BUSY_MINUTES = 5;
    static final int MAX_ERROR_LENGTH = 500;

    private final CloudinaryPendingDeletionRepository repository;
    private final TransactionTemplate own;
    private final TransactionTemplate caller;

    public JpaDeletionOutbox(CloudinaryPendingDeletionRepository repository, PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.own = new TransactionTemplate(transactionManager);
        this.own.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // MANDATORY: sin la transaccion del cambio no hay garantia de atomicidad, y es un error de programacion.
        this.caller = new TransactionTemplate(transactionManager);
        this.caller.setPropagationBehavior(TransactionDefinition.PROPAGATION_MANDATORY);
    }

    @Override
    public boolean reserveUpload(String publicId) {
        return inOwnTransaction(() -> {
            LocalDateTime now = now();

            if (repository.findByPublicId(publicId).isEmpty()) {
                repository.upsert(publicId, PendingReason.UPLOAD_COMPENSATION_FAILED.name(), null, now);
                return true;
            }

            return repository.reopenForUpload(publicId, now, now.minusMinutes(BUSY_MINUTES)) == 1;
        });
    }

    @Override
    public boolean confirmUpload(String publicId) {
        return Boolean.TRUE.equals(caller.execute(status -> repository.closeAsLinked(publicId, LINKED, now()) == 1));
    }

    @Override
    public void enqueueDeletion(String publicId) {
        caller.executeWithoutResult(status ->
                repository.upsert(publicId, PendingReason.DELETE_FAILED.name(), null, now()));
    }

    @Override
    public boolean claimFirstAttempt(String publicId) {
        return inOwnTransaction(() -> repository.claimFirst(publicId, now()) == 1);
    }

    @Override
    public boolean isReferenced(String publicIdOrPath) {
        return inOwnTransaction(() -> repository.countReferences(publicIdOrPath) > 0);
    }

    @Override
    public void markDeleted(String publicId, int attempt) {
        own.executeWithoutResult(status -> repository.markCompleted(publicId, attempt, now()));
    }

    @Override
    public void markFailed(String publicId, int attempt, String error) {
        String shortened = error == null || error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
        own.executeWithoutResult(status -> repository.markFailed(publicId, attempt, shortened));
    }

    private <T> T inOwnTransaction(Supplier<T> work) {
        return own.execute(status -> work.get());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(AppTime.ARGENTINA);
    }
}
