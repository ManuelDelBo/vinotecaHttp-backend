package com.utn.vinoteca.features.campaign.dto;

import com.utn.vinoteca.features.promotion.dto.PublicPromotionDTO;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Campana vigente para el publico. {@code promotions} viene vacia en el listado y completa en el detalle.
 *
 * {@code promotionCount} es la cantidad de promociones VISIBLES hoy (vigentes, activas y con al menos una variante con
 * descuento real: las mismas que muestra el detalle), no las asociadas a la campana. El listado solo incluye campanas con
 * al menos una; el detalle puede traer cero.
 */
public record PublicCampaignDTO(
        UUID id,
        String name,
        String description,
        String slug,
        String coverImageUrl,
        LocalDateTime startAt,
        LocalDateTime endAt,
        int promotionCount,
        List<PublicPromotionDTO> promotions) {
}
