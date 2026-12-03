package com.utn.corralon.features.promotion.entity;

import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/** Variante alcanzada por una promocion (alcance manual y explicito) y, en FIXED_PRICE, su precio promocional. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "promotion_variants")
public class PromotionVariantEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "promotion_id", nullable = false)
    private PromotionEntity promotion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_variant_id", nullable = false)
    private ProductVariantEntity variant;

    @Column(name = "fixed_price", precision = 19, scale = 2)
    private BigDecimal fixedPrice;
}
