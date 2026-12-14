package com.utn.vinoteca.features.promotion.repository;

import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.promotion.entity.PromotionEntity;
import com.utn.vinoteca.features.promotion.entity.PromotionScopeEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * Consultas de los alcances dinamicos. La pertenencia de una variante a un producto, categoria o marca se evalua EN
 * la consulta (con los datos de hoy): nada se copia, asi que lo que se cree o mueva despues entra o sale solo.
 */
@Repository
public interface PromotionScopeRepository extends JpaRepository<PromotionScopeEntity, Long> {

    /**
     * Pares (id de variante, promocion) vigentes ahora para un lote de variantes, por alcance dinamico. Mismas
     * condiciones que las variantes puntuales (promocion activa y vigente, campana publicada y vigente, variante y
     * producto activos). Un alcance de categoria o marca solo rige mientras esa categoria o marca esta ACTIVA: si se
     * desactiva, sus productos dejan de recibir la promocion y la reciben de nuevo al reactivarla. {@code DISTINCT}: si una variante coincide con varios alcances de la MISMA promocion, aparece
     * una sola vez.
     */
    @Query("SELECT DISTINCT v.id, p FROM ProductVariantEntity v JOIN v.product pr "
            + "JOIN PromotionScopeEntity s ON (s.product = pr OR s.category = pr.category OR s.brand = pr.brand) "
            + "LEFT JOIN s.category sc LEFT JOIN s.brand sb "
            + "JOIN s.promotion p LEFT JOIN p.campaign c "
            + "WHERE v.id IN :variantIds AND v.active = true AND pr.active = true "
            + "AND (s.product IS NOT NULL OR (s.category IS NOT NULL AND sc.active = true) "
            + "OR (s.brand IS NOT NULL AND sb.active = true)) "
            + "AND p.active = true AND p.startAt <= :now AND p.endAt > :now "
            + "AND (c IS NULL OR (c.active = true AND c.startAt <= :now AND c.endAt > :now))")
    List<Object[]> findCurrentMatches(@Param("variantIds") Collection<Long> variantIds,
                                      @Param("now") LocalDateTime now);

    /** Variantes activas (de productos activos) que HOY alcanzan los alcances dinamicos de una promocion. */
    @Query("SELECT DISTINCT v FROM ProductVariantEntity v JOIN FETCH v.product pr "
            + "JOIN PromotionScopeEntity s ON (s.product = pr OR s.category = pr.category OR s.brand = pr.brand) "
            + "LEFT JOIN s.category sc LEFT JOIN s.brand sb "
            + "WHERE s.promotion = :promotion AND v.active = true AND pr.active = true "
            + "AND (s.product IS NOT NULL OR (s.category IS NOT NULL AND sc.active = true) "
            + "OR (s.brand IS NOT NULL AND sb.active = true)) ORDER BY v.id")
    List<ProductVariantEntity> findVariantsOf(@Param("promotion") PromotionEntity promotion);
}
