package com.utn.corralon.features.campaign.dto;

import com.utn.corralon.features.promotion.dto.PromotionStatus;

import java.time.LocalDateTime;
import java.util.UUID;

/** Campana para la administracion. */
public record CampaignResponseDTO(
        UUID id,
        String name,
        String description,
        String slug,
        /** Ruta publica de la portada (por ejemplo /uploads/campaigns/x.jpg) o nulo. */
        String coverImageUrl,
        LocalDateTime startAt,
        LocalDateTime endAt,
        boolean active,
        PromotionStatus status,
        long promotionCount,
        /** «Enviar email al publicar la campaña» (desmarcada por defecto; se desmarca sola tras usarse). */
        boolean sendEmailOnPublish,
        /**
         * Solo en la respuesta de publicar: que paso con el correo (nulo si no se pidio). No se guarda: es el resultado de
         * ESA publicacion.
         */
        PublishEmailOutcomeDTO emailOutcome,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
