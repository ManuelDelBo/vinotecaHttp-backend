package com.utn.corralon.features.inventorySnapshot;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface InventorySnapshotRunRepository extends JpaRepository<InventorySnapshotRunEntity, Long> {

    boolean existsBySnapshotDateAndStatus(LocalDate snapshotDate, SnapshotRunStatus status);

    /** Primer dia con algun registro: antes no habia captura y no se reconstruye nada. */
    @Query("select min(r.snapshotDate) from InventorySnapshotRunEntity r")
    LocalDate firstRecordedDate();

    /** Fechas desde {@code from} que ya quedaron resueltas (capturadas o marcadas como faltantes). */
    @Query("""
            select distinct r.snapshotDate from InventorySnapshotRunEntity r
             where r.snapshotDate >= :from and r.status <> com.utn.corralon.features.inventorySnapshot.SnapshotRunStatus.FAILED
            """)
    List<LocalDate> resolvedDatesSince(@Param("from") LocalDate from);

    List<InventorySnapshotRunEntity> findBySnapshotDateOrderById(LocalDate snapshotDate);
}
