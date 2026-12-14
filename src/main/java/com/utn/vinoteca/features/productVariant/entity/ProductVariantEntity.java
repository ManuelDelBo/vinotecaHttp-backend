package com.utn.vinoteca.features.productVariant.entity;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.cost.CostSource;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.stockMovement.entity.StockMovementEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
// Cada UPDATE escribe solo las columnas que cambiaron. Sin esto, guardar una
// variante (por ejemplo al cambiarle el precio o desactivarla) reescribe
// tambien el stock con el valor que se habia leido, y pisa una venta
// confirmada entre la lectura y el guardado.
@DynamicUpdate
@Table(name = "productVariants")
public class ProductVariantEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "externalId", nullable = false, unique = true, updatable = false)
    @UuidGenerator
    private UUID externalId;

    @Column(name = "attribute", nullable = false)
    private String attribute;

    @Column(name = "price", nullable = false)
    private BigDecimal price;

    @Column(name = "stock", nullable = false)
    private Integer stock;

    @Builder.Default
    @Column(name = "active", nullable = false)
    private Boolean active = true;

    @Column(name = "wholesale_price")
    private BigDecimal wholesalePrice;

    @Column(name = "wholesaleMinQty")
    private Integer wholesaleMinQty;

    // ------------------------------------------------------------------ costo (V11): informacion solo administrativa.
    // Nunca va en los DTOs de variantes. NULL = costo desconocido (distinto de cero).

    /** Primer costo de la variante (estimado o informado). Las compras posteriores no lo cambian. */
    @Column(name = "initial_cost", precision = 19, scale = 4)
    private BigDecimal initialCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "initial_cost_source", length = 32)
    private CostSource initialCostSource;

    /** Costo promedio ponderado de adquisicion, con IVA. */
    @Column(name = "average_cost", precision = 19, scale = 4)
    private BigDecimal averageCost;

    @Enumerated(EnumType.STRING)
    @Column(name = "cost_source", length = 32)
    private CostSource costSource;

    /** Carga del costo inicial estimado: cuando y quien. */
    @Column(name = "cost_initialized_at")
    private LocalDateTime costInitializedAt;

    @Column(name = "cost_initialized_by_user_id")
    private Long costInitializedByUserId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productId", nullable = false)
    private ProductEntity product;

    @OneToMany(mappedBy = "variant")
    private List<StockMovementEntity> stockMovements;

    /** Alta (hora de Argentina). NULL en registros anteriores a la V12 sin una fuente confiable: no se inventa. */
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void stampCreation() {
        if (createdAt == null) {
            createdAt = AppTime.now();
        }
    }
}
