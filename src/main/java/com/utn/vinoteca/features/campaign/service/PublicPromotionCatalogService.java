package com.utn.vinoteca.features.campaign.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.campaign.dto.PublicCampaignDTO;
import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.campaign.repository.CampaignRepository;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.productVariant.repository.ProductVariantRepository;
import com.utn.vinoteca.features.promotion.dto.PublicPromotionDTO;
import com.utn.vinoteca.features.promotion.entity.PromotionEntity;
import com.utn.vinoteca.features.promotion.repository.PromotionRepository;
import com.utn.vinoteca.features.promotion.service.PromotionMapper;
import com.utn.vinoteca.features.promotion.service.PromotionResolver;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Lecturas PUBLICAS de campanas y promociones (visitantes y clientes). Solo muestran lo que hoy esta vigente (hora de
 * Argentina; inicio inclusivo, fin exclusivo), activo y con descuento real. Nada de lo administrativo (estado,
 * borradores, correo) sale por aca.
 */
@Service
public class PublicPromotionCatalogService {

    private final CampaignRepository campaignRepository;
    private final PromotionRepository promotionRepository;
    private final PromotionResolver resolver;
    private final ProductVariantRepository variantRepository;
    private final PromotionMapper promotionMapper;
    private final Clock clock;

    public PublicPromotionCatalogService(CampaignRepository campaignRepository,
                                         PromotionRepository promotionRepository,
                                         PromotionResolver resolver,
                                         ProductVariantRepository variantRepository,
                                         PromotionMapper promotionMapper,
                                         @Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.campaignRepository = campaignRepository;
        this.promotionRepository = promotionRepository;
        this.resolver = resolver;
        this.variantRepository = variantRepository;
        this.promotionMapper = promotionMapper;
        this.clock = clock;
    }

    /**
     * Campanas vigentes con al menos una promocion visible (sin el detalle de sus promociones, solo su cantidad). Una
     * campana vigente cuyas promociones no tienen hoy ningun descuento real (inactivas, fuera de fecha, sin variantes
     * activas...) no se lista: no hay nada que mostrarle al cliente.
     */
    @Transactional(readOnly = true)
    public List<PublicCampaignDTO> currentCampaigns() {
        LocalDateTime now = LocalDateTime.now(clock);
        List<PublicCampaignDTO> result = new ArrayList<>();

        for (CampaignEntity campaign : campaignRepository.findCurrent(now)) {
            int visible = publicPromotions(promotionRepository.findCurrentByCampaign(campaign.getId(), now), null).size();

            if (visible > 0) {
                result.add(toPublic(campaign, visible, List.of()));
            }
        }

        return result;
    }

    /** Detalle de una campana vigente con sus promociones vigentes. 404 si no existe o no esta vigente. */
    @Transactional(readOnly = true)
    public PublicCampaignDTO campaign(String slug) {
        LocalDateTime now = LocalDateTime.now(clock);

        CampaignEntity campaign = campaignRepository.findCurrentBySlug(slug, now)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found. Slug: ", slug));

        List<PublicPromotionDTO> promotions = publicPromotions(promotionRepository.findCurrentByCampaign(campaign.getId(), now), null);

        return toPublic(campaign, promotions.size(), promotions);
    }

    /** Promociones vigentes que no pertenecen a ninguna campana. */
    @Transactional(readOnly = true)
    public List<PublicPromotionDTO> independentPromotions() {
        return publicPromotions(promotionRepository.findCurrentIndependent(LocalDateTime.now(clock)), null);
    }

    /** Promociones vigentes que hoy alcanzan a una variante (independientes y de campanas vigentes). */
    @Transactional(readOnly = true)
    public List<PublicPromotionDTO> promotionsForVariant(UUID variantExternalId) {
        ProductVariantEntity variant = variantRepository.findByExternalIdAndActiveTrue(variantExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Variant not found. ID: ", variantExternalId));

        List<PromotionResolver.Match> matches = resolver
                .currentFor(List.of(variant), LocalDateTime.now(clock)).getOrDefault(variant.getId(), List.of());

        List<PublicPromotionDTO> result = new ArrayList<>();
        for (PromotionResolver.Match match : matches) {
            PublicPromotionDTO dto = promotionMapper.toPublic(match.promotion(), List.of(match), variantExternalId);
            if (dto != null) {
                result.add(dto);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ interno

    private List<PublicPromotionDTO> publicPromotions(List<PromotionEntity> promotions, UUID onlyVariantId) {
        List<PublicPromotionDTO> result = new ArrayList<>();
        for (PromotionEntity promotion : promotions) {
            PublicPromotionDTO dto = promotionMapper.toPublic(promotion, resolver.variantsOf(promotion), onlyVariantId);
            if (dto != null) {
                result.add(dto);
            }
        }
        return result;
    }

    private static PublicCampaignDTO toPublic(CampaignEntity campaign, int promotionCount, List<PublicPromotionDTO> promotions) {
        return new PublicCampaignDTO(
                campaign.getExternalId(),
                campaign.getName(),
                campaign.getDescription(),
                campaign.getSlug(),
                CampaignMapper.coverUrl(campaign),
                campaign.getStartAt(),
                campaign.getEndAt(),
                promotionCount,
                promotions);
    }
}
