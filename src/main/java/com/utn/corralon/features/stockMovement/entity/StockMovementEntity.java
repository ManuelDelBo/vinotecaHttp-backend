package com.utn.corralon.features.stockMovement.entity;

import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.stockMovement.enums.StockMovementType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder

@Entity
@Table(name = "stockMovements")
public class StockMovementEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @UuidGenerator
    @Column(name = "externalId", nullable = false, unique = true)
    private UUID externalId;

    @Enumerated(EnumType.STRING)
    @Column(name = "stockMovementType", nullable = false)
    private StockMovementType type;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "movementDate", nullable = false)
    private LocalDateTime movementDate;

    @Column(name = "reason", length = 500)
    private String reason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "variantId", nullable = false)
    private ProductVariantEntity variant;

    // Trazabilidad de pedido y autor (NULL en movimientos historicos o manuales).
    // Se mapean como IDs escalares: son columnas de auditoria opcionales, sin navegacion
    // de entidades en esta etapa. Las FKs y el CHECK compuesto los garantiza la base.
    @Column(name = "orderId")
    private Long orderId;

    @Column(name = "orderItemId")
    private Long orderItemId;

    @Column(name = "resultingStock")
    private Integer resultingStock;

    @Column(name = "createdByUserId")
    private Long createdByUserId;

    // ------------------------------------------------------------------ costo (V11). NULL en movimientos anteriores.

    /** Costo unitario de las unidades de este movimiento (compra: el pagado; salida: el promedio con el que salieron). */
    @Column(name = "unit_cost", precision = 19, scale = 4)
    private BigDecimal unitCost;

    /** Costo promedio de la variante despues del movimiento. */
    @Column(name = "average_cost_after", precision = 19, scale = 4)
    private BigDecimal averageCostAfter;

    /** Proveedor de una compra, si se informo. */
    @Column(name = "supplier_id")
    private Long supplierId;

    /** Fecha de ingreso de la mercaderia. Solo la tienen las recepciones de compra: es lo que las distingue. */
    @Column(name = "received_on")
    private LocalDate receivedOn;

}
