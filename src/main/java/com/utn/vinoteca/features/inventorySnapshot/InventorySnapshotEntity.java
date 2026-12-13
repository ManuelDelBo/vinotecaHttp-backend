package com.utn.vinoteca.features.inventorySnapshot;

import com.utn.vinoteca.features.cost.CostSource;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Estado del inventario de una variante en una fecha (una fila por variante y fecha). Solo lectura: las filas las
 * inserta {@link InventorySnapshotRepository#captureAll} y no se modifican. Los importes incluyen IVA; costo
 * desconocido = NULL, distinto de cero.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "inventory_snapshots")
public class InventorySnapshotEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "snapshot_date", nullable = false)
    private LocalDate snapshotDate;

    @Column(name = "variant_id", nullable = false)
    private Long variantId;

    @Column(name = "captured_at", nullable = false)
    private LocalDateTime capturedAt;

    @Column(name = "stock", nullable = false)
    private Integer stock;

    @Column(name = "average_cost", precision = 19, scale = 4)
    private BigDecimal averageCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "cost_source", length = 32)
    private CostSource costSource;

    @Column(name = "sale_price", nullable = false, precision = 19, scale = 2)
    private BigDecimal salePrice;

    /** stock x costo promedio; NULL si el costo no se conocia. */
    @Column(name = "cost_value", precision = 24, scale = 4)
    private BigDecimal costValue;

    /** stock x precio de venta de lista (valor potencial). */
    @Column(name = "sale_value", nullable = false, precision = 24, scale = 2)
    private BigDecimal saleValue;

    /** Variante y producto activos al capturar. */
    @Column(name = "variant_active", nullable = false)
    private boolean variantActive;
}
