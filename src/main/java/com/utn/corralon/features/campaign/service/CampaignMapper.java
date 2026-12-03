package com.utn.corralon.features.campaign.service;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.campaign.dto.CampaignResponseDTO;
import com.utn.corralon.features.campaign.dto.PublishEmailOutcomeDTO;
import com.utn.corralon.features.campaign.entity.CampaignEntity;
import com.utn.corralon.features.promotion.dto.PromotionStatus;
import com.utn.corralon.features.promotion.repository.PromotionRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

@Component
public class CampaignMapper {

    private static final String PUBLIC_PREFIX = "/uploads/";

    private final PromotionRepository promotionRepository;
    private final Clock clock;

    public CampaignMapper(PromotionRepository promotionRepository, @Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.promotionRepository = promotionRepository;
        this.clock = clock;
    }

    public CampaignResponseDTO toResponse(CampaignEntity campaign) {
        return toResponse(campaign, null);
    }

    /** {@code emailOutcome} solo se informa al publicar (que paso con el correo de ESA publicacion). */
    public CampaignResponseDTO toResponse(CampaignEntity campaign, PublishEmailOutcomeDTO emailOutcome) {
        return new CampaignResponseDTO(
                campaign.getExternalId(),
                campaign.getName(),
                campaign.getDescription(),
                campaign.getSlug(),
                coverUrl(campaign),
                campaign.getStartAt(),
                campaign.getEndAt(),
                campaign.isActive(),
                PromotionStatus.of(campaign.isActive(), campaign.getStartAt(), campaign.getEndAt(),
                        LocalDateTime.now(clock)),
                promotionRepository.countByCampaignId(campaign.getId()),
                campaign.isSendEmailOnPublish(),
                emailOutcome,
                campaign.getCreatedAt(),
                campaign.getUpdatedAt());
    }

    public static String coverUrl(CampaignEntity campaign) {
        return campaign.getCoverImagePath() == null || campaign.getCoverImagePath().isBlank()
                ? null
                : PUBLIC_PREFIX + campaign.getCoverImagePath().replace("\\", "/");
    }
}
