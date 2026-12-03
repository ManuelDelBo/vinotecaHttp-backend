package com.utn.corralon.features.imageStorage.pending;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.imageStorage.ImageStorageGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Procesa los pendientes del outbox: borrados que no se llegaron a hacer y subidas que nunca quedaron referenciadas. Sin
 * transaccion alrededor de la llamada a Cloudinary: cada paso es una escritura corta y atomica.
 */
@Service
@Slf4j
public class PendingDeletionRetryService {

    private static final int MAX_CONSECUTIVE_FAILURES = 3;

    public record Summary(int completed, int failed, int skipped) {
    }

    private final CloudinaryPendingDeletionRepository repository;
    private final ImageStorageGateway imageStorage;
    private final PendingRetryProperties properties;
    private final Clock clock;

    public PendingDeletionRetryService(CloudinaryPendingDeletionRepository repository, ImageStorageGateway imageStorage,
                                       PendingRetryProperties properties,
                                       @Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.repository = repository;
        this.imageStorage = imageStorage;
        this.properties = properties;
        this.clock = clock;
    }

    public Summary retryDue() {
        int completed = 0;
        int failed = 0;
        int skipped = 0;
        int consecutiveFailures = 0;

        LocalDateTime started = LocalDateTime.now(clock);

        // Primer filtro con la espera minima; la espera real de cada fila (que crece) se comprueba al reservar.
        var due = repository.findDue(properties.maxAttempts(), started.minus(properties.delayAfter(1)),
                started.minusMinutes(properties.uploadGraceMinutes()), PageRequest.of(0, properties.batchSize()));

        for (CloudinaryPendingDeletionEntity pending : due) {
            LocalDateTime now = LocalDateTime.now(clock);
            Duration wait = properties.delayAfter(Math.max(pending.getAttempts(), 1));

            if (repository.claim(pending.getId(), pending.getAttempts(), now.minus(wait), now) != 1) {
                skipped++;
                continue;
            }

            switch (imageStorage.deleteClaimed(pending.getPublicId(), pending.getAttempts() + 1)) {
                case DELETED -> {
                    completed++;
                    consecutiveFailures = 0;
                }
                case IN_USE -> skipped++;
                case FAILED -> {
                    failed++;
                    consecutiveFailures++;
                }
            }

            // El servicio parece caido: se deja el resto para la proxima pasada.
            if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                break;
            }
        }

        if (completed + failed + skipped > 0) {
            log.info("Cloudinary: pendientes procesados: eliminados={} fallidos={} omitidos={}", completed, failed, skipped);
        }

        return new Summary(completed, failed, skipped);
    }
}
