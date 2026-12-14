package com.utn.vinoteca.features.imageStorage.pending;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dispara el reintento y vuelve enseguida: el trabajo (llamadas a Cloudinary, que pueden tardar) corre en un hilo PROPIO,
 * asi que no demora el vencimiento de pedidos ni las demas tareas programadas. El executor no es un bean a proposito:
 * declarar un TaskScheduler o un Executor cambiaria la configuracion automatica que usa el resto de la aplicacion.
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "app.storage.pending-retry", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PendingDeletionRetryScheduler {

    private final PendingDeletionRetryService retryService;
    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "cloudinary-pending-retry");
        thread.setDaemon(true);
        return thread;
    });

    public PendingDeletionRetryScheduler(PendingDeletionRetryService retryService) {
        this.retryService = retryService;
    }

    @Scheduled(
            fixedDelayString = "${app.storage.pending-retry.interval-ms:900000}",
            initialDelayString = "${app.storage.pending-retry.initial-delay-ms:120000}"
    )
    public void retry() {
        // Si la pasada anterior sigue en curso no se acumulan otras.
        if (!running.compareAndSet(false, true)) {
            return;
        }

        try {
            executor.execute(this::runOnce);
        } catch (RejectedExecutionException ex) {
            running.set(false);
        }
    }

    private void runOnce() {
        try {
            retryService.retryDue();
        } catch (RuntimeException ex) {
            log.error("No se pudieron reintentar las eliminaciones pendientes de Cloudinary", ex);
        } finally {
            running.set(false);
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
