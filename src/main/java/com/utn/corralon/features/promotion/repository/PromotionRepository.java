package com.utn.corralon.features.promotion.repository;

import com.utn.corralon.features.promotion.entity.PromotionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PromotionRepository extends JpaRepository<PromotionEntity, Long> {

    Optional<PromotionEntity> findByExternalId(UUID externalId);

    long countByCampaignId(Long campaignId);

    List<PromotionEntity> findByCampaignIdOrderByIdAsc(Long campaignId);

    /** Promociones de la campana cuya vigencia se sale de la ventana indicada. */
    @Query("SELECT p FROM PromotionEntity p WHERE p.campaign.id = :campaignId AND (p.startAt < :start OR p.endAt > :end)")
    List<PromotionEntity> findOutsideWindow(@Param("campaignId") Long campaignId,
                                            @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);

    /**
     * Listado administrativo. {@code independent}: true = solo sin campana, false = solo con campana, nulo = todas.
     */
    @Query("SELECT p FROM PromotionEntity p WHERE (:active IS NULL OR p.active = :active) "
            + "AND (:campaignId IS NULL OR p.campaign.id = :campaignId) "
            + "AND (:independent IS NULL OR (:independent = true AND p.campaign IS NULL) "
            + "OR (:independent = false AND p.campaign IS NOT NULL))")
    Page<PromotionEntity> search(@Param("active") Boolean active, @Param("campaignId") Long campaignId,
                                 @Param("independent") Boolean independent, Pageable pageable);

    /** Promociones independientes vigentes (inicio inclusivo, fin exclusivo). */
    @Query("SELECT p FROM PromotionEntity p WHERE p.campaign IS NULL AND p.active = true "
            + "AND p.startAt <= :now AND p.endAt > :now ORDER BY p.id")
    List<PromotionEntity> findCurrentIndependent(@Param("now") LocalDateTime now);

    /** Promociones vigentes de una campana (la campana ya se valido como vigente). */
    @Query("SELECT p FROM PromotionEntity p WHERE p.campaign.id = :campaignId AND p.active = true "
            + "AND p.startAt <= :now AND p.endAt > :now ORDER BY p.id")
    List<PromotionEntity> findCurrentByCampaign(@Param("campaignId") Long campaignId, @Param("now") LocalDateTime now);
}
