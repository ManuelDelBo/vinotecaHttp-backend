package com.utn.vinoteca.features.inventorySnapshot;

import com.utn.vinoteca.config.AppTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

/**
 * Captura diaria del inventario. Se puede invocar las veces que haga falta: a lo sumo hay una captura exitosa por fecha
 * y nunca se sobrescribe. La fecha es siempre la del momento real de ejecucion (hora de Argentina): los dias que
 * pasaron sin captura quedan como MISSED y no se completan.
 */
@Service
public class InventorySnapshotService {

    /** Hasta este tiempo despues de las 00:00 la captura se considera puntual. */
    static final Duration ON_TIME_WINDOW = Duration.ofMinutes(15);

    private static final Logger log = LoggerFactory.getLogger(InventorySnapshotService.class);

    private final InventorySnapshotRepository snapshots;
    private final InventorySnapshotRunRepository runs;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public InventorySnapshotService(InventorySnapshotRepository snapshots, InventorySnapshotRunRepository runs,
                                    PlatformTransactionManager transactionManager,
                                    @Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.snapshots = snapshots;
        this.runs = runs;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public enum Outcome { CAPTURED, ALREADY_CAPTURED, FAILED }

    public synchronized Outcome captureToday() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();

        recordMissedDays(today);

        if (runs.existsBySnapshotDateAndStatus(today, SnapshotRunStatus.SUCCESS)) {
            return Outcome.ALREADY_CAPTURED;
        }

        try {
            transaction.executeWithoutResult(status -> capture(today, now));
            return Outcome.CAPTURED;
        } catch (RuntimeException failure) {
            // Otra instancia pudo ganar la carrera (la base admite un solo SUCCESS por fecha).
            if (runs.existsBySnapshotDateAndStatus(today, SnapshotRunStatus.SUCCESS)) {
                return Outcome.ALREADY_CAPTURED;
            }
            recordFailure(today, now, failure);
            return Outcome.FAILED;
        }
    }

    /** El resultado y las filas se guardan juntos: o queda todo el dia o no queda nada. */
    private void capture(LocalDate today, LocalDateTime now) {
        InventorySnapshotRunEntity run = InventorySnapshotRunEntity.of(today, SnapshotRunStatus.SUCCESS, now);
        run.setTiming(Duration.between(today.atStartOfDay(), now).compareTo(ON_TIME_WINDOW) <= 0
                ? SnapshotTiming.ON_TIME : SnapshotTiming.LATE);
        run = runs.saveAndFlush(run);

        run.setVariantsCaptured(snapshots.captureAll(today, now));
        run.setFinishedAt(LocalDateTime.now(clock));
        runs.save(run);
        log.info("Inventario capturado para {}: {} variantes ({})", today, run.getVariantsCaptured(), run.getTiming());
    }

    private void recordFailure(LocalDate today, LocalDateTime startedAt, RuntimeException failure) {
        log.error("No se pudo capturar el inventario de {}", today, failure);
        InventorySnapshotRunEntity run = InventorySnapshotRunEntity.of(today, SnapshotRunStatus.FAILED, startedAt);
        run.setFinishedAt(LocalDateTime.now(clock));
        String message = failure.getClass().getSimpleName() + ": " + failure.getMessage();
        run.setErrorMessage(message.substring(0, Math.min(message.length(), 500)));
        runs.save(run);
    }

    private void recordMissedDays(LocalDate today) {
        LocalDate first = runs.firstRecordedDate();
        if (first == null) {
            return;
        }
        Set<LocalDate> resolved = new HashSet<>(runs.resolvedDatesSince(first));
        LocalDateTime now = LocalDateTime.now(clock);
        for (LocalDate day = first; day.isBefore(today); day = day.plusDays(1)) {
            if (!resolved.contains(day)) {
                InventorySnapshotRunEntity run = InventorySnapshotRunEntity.of(day, SnapshotRunStatus.MISSED, now);
                run.setErrorMessage("Sin captura ese dia (sistema detenido o intentos fallidos). No se reconstruye.");
                runs.save(run);
                log.warn("El inventario del dia {} no se capturo: queda registrado como faltante", day);
            }
        }
    }
}
