package com.utn.corralon.integration;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.cost.CostSource;
import com.utn.corralon.features.inventorySnapshot.InventorySnapshotEntity;
import com.utn.corralon.features.inventorySnapshot.InventorySnapshotRepository;
import com.utn.corralon.features.inventorySnapshot.InventorySnapshotRunEntity;
import com.utn.corralon.features.inventorySnapshot.InventorySnapshotRunRepository;
import com.utn.corralon.features.inventorySnapshot.InventorySnapshotService;
import com.utn.corralon.features.inventorySnapshot.SnapshotRunStatus;
import com.utn.corralon.features.inventorySnapshot.SnapshotTiming;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;

/** Captura diaria del inventario: contenido, idempotencia, fallos y dias sin captura (reloj fijo y MySQL). */
class InventorySnapshotIntegrationTest extends AbstractMySqlIntegrationTest {

    private static final LocalDate FIRST = LocalDate.of(2030, 3, 1);

    @Autowired
    private InventorySnapshotRepository snapshots;

    @Autowired
    private InventorySnapshotRunRepository runs;

    @BeforeEach
    void startWithoutHistory() {
        snapshots.deleteAllInBatch();
        runs.deleteAllInBatch();
    }

    @Test
    void capturesEveryVariantOncePerDay_andNeverOverwrites() {
        ProductVariantEntity known = createVariant(4);
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity stored = productVariantRepository.findById(known.getId()).orElseThrow();
            stored.setAverageCost(new BigDecimal("60.5000"));
            stored.setCostSource(CostSource.MIXED);
        });
        ProductVariantEntity unknown = addVariant(known, "Inactiva", "250", 3, false);

        assertThat(at("2030-03-01T00:00:05").captureToday()).isEqualTo(InventorySnapshotService.Outcome.CAPTURED);

        InventorySnapshotEntity row = rowOf(FIRST, known);
        assertThat(row.getStock()).isEqualTo(4);
        assertThat(row.getAverageCost()).isEqualByComparingTo("60.5");
        assertThat(row.getCostSource()).isEqualTo(CostSource.MIXED);
        assertThat(row.getSalePrice()).isEqualByComparingTo("100");
        assertThat(row.getCostValue()).isEqualByComparingTo("242");
        assertThat(row.getSaleValue()).isEqualByComparingTo("400");
        assertThat(row.isVariantActive()).isTrue();
        assertThat(row.getCapturedAt()).isEqualTo(LocalDateTime.parse("2030-03-01T00:00:05"));

        // Inactiva y sin costo: se guarda igual; el costo desconocido no es cero.
        InventorySnapshotEntity other = rowOf(FIRST, unknown);
        assertThat(other.isVariantActive()).isFalse();
        assertThat(other.getAverageCost()).isNull();
        assertThat(other.getCostValue()).isNull();
        assertThat(other.getSaleValue()).isEqualByComparingTo("750");

        long total = snapshots.count();
        assertThat(total).isEqualTo(productVariantRepository.count());
        setStock(known, 99);

        assertThat(at("2030-03-01T00:15:00").captureToday())
                .isEqualTo(InventorySnapshotService.Outcome.ALREADY_CAPTURED);
        assertThat(snapshots.count()).isEqualTo(total);
        assertThat(rowOf(FIRST, known).getStock()).isEqualTo(4);
        assertThat(runs.findBySnapshotDateOrderById(FIRST)).singleElement().satisfies(run -> {
            assertThat(run.getStatus()).isEqualTo(SnapshotRunStatus.SUCCESS);
            assertThat(run.getTiming()).isEqualTo(SnapshotTiming.ON_TIME);
            assertThat(run.getVariantsCaptured()).isEqualTo((int) total);
        });
    }

    @Test
    void afterBeingOff_theMissingDaysAreRecorded_notInvented() {
        createVariant(1);
        at("2030-03-01T00:00:00").captureToday();
        long perDay = snapshots.count();

        assertThat(at("2030-03-04T10:30:00").captureToday()).isEqualTo(InventorySnapshotService.Outcome.CAPTURED);
        at("2030-03-04T10:45:00").captureToday();

        for (int day = 2; day <= 3; day++) {
            LocalDate missed = LocalDate.of(2030, 3, day);
            assertThat(runs.findBySnapshotDateOrderById(missed)).singleElement()
                    .extracting(InventorySnapshotRunEntity::getStatus).isEqualTo(SnapshotRunStatus.MISSED);
            assertThat(snapshots.findBySnapshotDate(missed)).isEmpty();
        }
        assertThat(snapshots.count()).isEqualTo(perDay * 2);
        assertThat(runs.findBySnapshotDateOrderById(LocalDate.of(2030, 3, 4))).singleElement().satisfies(run -> {
            assertThat(run.getTiming()).isEqualTo(SnapshotTiming.LATE);
            assertThat(run.getStartedAt()).isEqualTo(LocalDateTime.parse("2030-03-04T10:30:00"));
        });
    }

    @Test
    void failureLeavesNothingBehind_isRecorded_andTheRetryCompletesIt() {
        createVariant(1);
        InventorySnapshotRepository broken = Mockito.mock(InventorySnapshotRepository.class);
        Mockito.when(broken.captureAll(any(), any())).thenThrow(new IllegalStateException("sin conexion"));

        InventorySnapshotService failing =
                new InventorySnapshotService(broken, runs, transactionManager, clock("2030-03-01T00:00:00"));
        assertThat(failing.captureToday()).isEqualTo(InventorySnapshotService.Outcome.FAILED);

        assertThat(snapshots.count()).isZero();
        assertThat(runs.findBySnapshotDateOrderById(FIRST)).singleElement().satisfies(run -> {
            assertThat(run.getStatus()).isEqualTo(SnapshotRunStatus.FAILED);
            assertThat(run.getErrorMessage()).contains("sin conexion");
        });

        assertThat(at("2030-03-01T00:15:01").captureToday()).isEqualTo(InventorySnapshotService.Outcome.CAPTURED);
        assertThat(runs.findBySnapshotDateOrderById(FIRST)).extracting(InventorySnapshotRunEntity::getStatus)
                .containsExactly(SnapshotRunStatus.FAILED, SnapshotRunStatus.SUCCESS);
        assertThat(runs.findBySnapshotDateOrderById(FIRST).get(1).getTiming()).isEqualTo(SnapshotTiming.LATE);
    }

    @Test
    void aDayThatOnlyFailed_endsAsMissed() {
        InventorySnapshotRepository broken = Mockito.mock(InventorySnapshotRepository.class);
        Mockito.when(broken.captureAll(any(), any())).thenThrow(new IllegalStateException("error"));
        new InventorySnapshotService(broken, runs, transactionManager, clock("2030-03-01T00:00:00")).captureToday();

        at("2030-03-02T00:00:00").captureToday();

        assertThat(runs.findBySnapshotDateOrderById(FIRST)).extracting(InventorySnapshotRunEntity::getStatus)
                .containsExactly(SnapshotRunStatus.FAILED, SnapshotRunStatus.MISSED);
        assertThat(snapshots.findBySnapshotDate(FIRST)).isEmpty();
    }

    @Test
    void theDateIsTheArgentineOne() {
        createVariant(1);
        // 02:59 UTC del dia 2 todavia es el dia 1 en Argentina.
        Clock almostMidnight = Clock.fixed(java.time.Instant.parse("2030-03-02T02:59:00Z"), AppTime.ARGENTINA);

        new InventorySnapshotService(snapshots, runs, transactionManager, almostMidnight).captureToday();

        assertThat(snapshots.findBySnapshotDate(FIRST)).isNotEmpty();
        assertThat(snapshots.findBySnapshotDate(FIRST.plusDays(1))).isEmpty();
    }

    // ------------------------------------------------------------- ayudas

    private static Clock clock(String argentineTime) {
        return Clock.fixed(LocalDateTime.parse(argentineTime).atZone(AppTime.ARGENTINA).toInstant(), AppTime.ARGENTINA);
    }

    private InventorySnapshotService at(String argentineTime) {
        return new InventorySnapshotService(snapshots, runs, transactionManager, clock(argentineTime));
    }

    private InventorySnapshotEntity rowOf(LocalDate date, ProductVariantEntity variant) {
        return snapshots.findBySnapshotDate(date).stream()
                .filter(row -> row.getVariantId().equals(variant.getId()))
                .findFirst().orElseThrow();
    }

    private void setStock(ProductVariantEntity variant, int stock) {
        transaction().executeWithoutResult(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow().setStock(stock));
    }
}
