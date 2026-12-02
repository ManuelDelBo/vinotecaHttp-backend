package com.utn.corralon.features.campaign.dto;

import com.utn.corralon.features.promotion.dto.PublicPromotionDTO;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Campana vigente para el publico. {@code promotions} viene vacia en el listado y completa en el detalle.
 */
public record PublicCampaignDTO(
        UUID id,
        String name,
        String description,
        String slug,
        String coverImageUrl,
        LocalDateTime startAt,
        LocalDateTime endAt,
        List<PublicPromotionDTO> promotions) {
}
