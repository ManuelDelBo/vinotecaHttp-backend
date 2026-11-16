package com.utn.corralon.features.productVariant.entity;

import com.utn.corralon.features.product.entity.ProductEntity;
import com.utn.corralon.features.stockMovement.entity.StockMovementEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productId", nullable = false)
    private ProductEntity product;

    @OneToMany(mappedBy = "variant")
    private List<StockMovementEntity> stockMovements;

}