package com.utn.vinoteca.features.promotion.entity;

import com.utn.vinoteca.features.brand.entity.BrandEntity;
import com.utn.vinoteca.features.category.entity.CategoryEntity;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * Un alcance dinamico de una promocion: exactamente uno de producto, categoria o marca (lo garantiza el CHECK de la
 * base y {@link #assertConsistent()}). No guarda variantes: la pertenencia se resuelve al consultar los precios.
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "promotion_scopes")
public class PromotionScopeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "promotion_id", nullable = false)
    private PromotionEntity promotion;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_type", nullable = false, length = 10)
    private PromotionScopeType scopeType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private ProductEntity product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private CategoryEntity category;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_id")
    private BrandEntity brand;

    @PrePersist
    @PreUpdate
    void assertConsistent() {
        boolean ok = switch (scopeType) {
            case PRODUCT -> product != null && category == null && brand == null;
            case CATEGORY -> category != null && product == null && brand == null;
            case BRAND -> brand != null && product == null && category == null;
        };

        if (!ok) {
            throw new IllegalStateException("Un alcance " + scopeType + " apunta a exactamente un destino de su tipo.");
        }
    }

    public boolean matches(PromotionScopeType type, Long targetId) {
        return scopeType == type && targetId != null && targetId.equals(targetIdValue());
    }

    public Long targetIdValue() {
        return switch (scopeType) {
            case PRODUCT -> product.getId();
            case CATEGORY -> category.getId();
            case BRAND -> brand.getId();
        };
    }
}
