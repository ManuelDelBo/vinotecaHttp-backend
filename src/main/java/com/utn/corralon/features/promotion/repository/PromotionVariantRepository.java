package com.utn.corralon.features.promotion.repository;

import com.utn.corralon.features.promotion.entity.PromotionVariantEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Repository
public interface PromotionVariantRepository extends JpaRepository<PromotionVariantEntity, Long> {

    /**
     * Resolutor de promociones vigentes para un lote de variantes: UNA consulta. Condiciones (todas):
     * promocion activa y vigente en {@code now} (inicio inclusivo, fin exclusivo, hora de Argentina), campana
     * (si tiene) activa y vigente, y variante y producto activos. {@code now} siempre se pasa como parametro: no se
     * usa el reloj de MySQL.
     */
    @Query("SELECT pv FROM PromotionVariantEntity pv JOIN FETCH pv.promotion p JOIN FETCH pv.variant v "
            + "LEFT JOIN p.campaign c "
            + "WHERE v.id IN :variantIds AND v.active = true AND v.product.active = true "
            + "AND p.active = true AND p.startAt <= :now AND p.endAt > :now "
            + "AND (c IS NULL OR (c.active = true AND c.startAt <= :now AND c.endAt > :now))")
    List<PromotionVariantEntity> findCurrentForVariants(@Param("variantIds") Collection<Long> variantIds,
                                                        @Param("now") LocalDateTime now);

    /** Variantes (con su producto) de un conjunto de promociones, para los listados publicos. */
    @Query("SELECT pv FROM PromotionVariantEntity pv JOIN FETCH pv.variant v JOIN FETCH v.product pr "
            + "WHERE pv.promotion.id IN :promotionIds ORDER BY pv.promotion.id, pv.id")
    List<PromotionVariantEntity> findByPromotionIds(@Param("promotionIds") Collection<Long> promotionIds);
}
