package com.utn.vinoteca.features.inventorySnapshot;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Cuando capturar: a las 00:00 de Argentina, al arrancar el backend y cada 15 minutos (reintento y equipo suspendido).
 * La captura es idempotente, asi que repetir no duplica nada.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.inventory-snapshots.enabled", havingValue = "true", matchIfMissing = true)
public class InventorySnapshotScheduler {

    private static final Logger log = LoggerFactory.getLogger(InventorySnapshotScheduler.class);

    private final InventorySnapshotService service;

    @Scheduled(cron = "0 0 0 * * *", zone = "America/Argentina/Buenos_Aires")
    void atMidnight() {
        run();
    }

    @EventListener(ApplicationReadyEvent.class)
    void onStartup() {
        run();
    }

    @Scheduled(initialDelayString = "${app.inventory-snapshots.retry-ms:900000}",
            fixedDelayString = "${app.inventory-snapshots.retry-ms:900000}")
    void retry() {
        run();
    }

    private void run() {
        try {
            service.captureToday();
        } catch (RuntimeException failure) {
            // Un fallo (por ejemplo, la base caida) no debe impedir que la aplicacion arranque o siga.
            log.error("No se pudo ejecutar la captura del inventario", failure);
        }
    }
}
