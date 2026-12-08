package com.utn.corralon.features.inventorySnapshot;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public interface InventorySnapshotRepository extends JpaRepository<InventorySnapshotEntity, Long> {

    /**
     * Copia todas las variantes en UNA sentencia: la base entrega un estado consistente (no puede leer una venta o un
     * ingreso a medio aplicar).
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO inventory_snapshots (snapshot_date, variant_id, captured_at, stock, average_cost, cost_source,
                                             sale_price, cost_value, sale_value, variant_active)
            SELECT :snapshotDate, v.id, :capturedAt, v.stock, v.average_cost, v.cost_source,
                   v.price, v.stock * v.average_cost, v.stock * v.price, (v.active AND p.active)
              FROM product_variants v
              JOIN products p ON p.id = v.product_id
            """)
    int captureAll(@Param("snapshotDate") LocalDate snapshotDate, @Param("capturedAt") LocalDateTime capturedAt);

    List<InventorySnapshotEntity> findBySnapshotDate(LocalDate snapshotDate);
}
