package com.utn.vinoteca.features.campaign.repository;

import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface CampaignRepository extends JpaRepository<CampaignEntity, Long> {

    Optional<CampaignEntity> findByExternalId(UUID externalId);

    /**
     * Lectura con bloqueo de escritura: la publicacion toma la fila antes de cambiarla. Asi, dos pedidos simultaneos de
     * publicar la misma campana no pueden ver ambos «todavia no publicada» (y enviar el correo dos veces): el segundo
     * espera, ve la campana ya publicada y no hace nada.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CampaignEntity c WHERE c.externalId = :externalId")
    Optional<CampaignEntity> findByExternalIdForUpdate(@Param("externalId") UUID externalId);

    boolean existsByExternalId(UUID externalId);

    boolean existsBySlug(String slug);

    boolean existsBySlugAndIdNot(String slug, Long id);

    @Query("SELECT c FROM CampaignEntity c WHERE (:active IS NULL OR c.active = :active)")
    Page<CampaignEntity> search(@Param("active") Boolean active, Pageable pageable);

    /** Campanas publicadas y dentro de su vigencia: inicio inclusivo, fin exclusivo. {@code now} es hora de Argentina. */
    @Query("SELECT c FROM CampaignEntity c WHERE c.active = true AND c.startAt <= :now AND c.endAt > :now "
            + "ORDER BY c.startAt DESC, c.id DESC")
    List<CampaignEntity> findCurrent(@Param("now") LocalDateTime now);

    @Query("SELECT c FROM CampaignEntity c WHERE c.slug = :slug AND c.active = true "
            + "AND c.startAt <= :now AND c.endAt > :now")
    Optional<CampaignEntity> findCurrentBySlug(@Param("slug") String slug, @Param("now") LocalDateTime now);
}
