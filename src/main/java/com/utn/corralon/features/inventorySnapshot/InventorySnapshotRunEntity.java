package com.utn.corralon.features.inventorySnapshot;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Resultado de cada ejecucion de la captura diaria. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "inventory_snapshot_runs")
public class InventorySnapshotRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "snapshot_date", nullable = false)
    private LocalDate snapshotDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private SnapshotRunStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "timing", length = 16)
    private SnapshotTiming timing;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at", nullable = false)
    private LocalDateTime finishedAt;

    @Column(name = "variants_captured", nullable = false)
    private int variantsCaptured;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    static InventorySnapshotRunEntity of(LocalDate date, SnapshotRunStatus status, LocalDateTime at) {
        InventorySnapshotRunEntity run = new InventorySnapshotRunEntity();
        run.snapshotDate = date;
        run.status = status;
        run.startedAt = at;
        run.finishedAt = at;
        return run;
    }
}
