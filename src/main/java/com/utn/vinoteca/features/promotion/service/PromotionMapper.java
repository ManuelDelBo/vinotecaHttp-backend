package com.utn.vinoteca.features.promotion.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.pricing.engine.PriceLine;
import com.utn.vinoteca.features.pricing.engine.PriceQuote;
import com.utn.vinoteca.features.pricing.engine.PriceSource;
import com.utn.vinoteca.features.pricing.engine.PricingEngine;
import com.utn.vinoteca.features.pricing.engine.PromotionRule;
import com.utn.vinoteca.features.pricing.engine.PromotionType;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.promotion.dto.PromotionResponseDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionStatus;
import com.utn.vinoteca.features.promotion.dto.PublicPromotionDTO;
import com.utn.vinoteca.features.promotion.entity.PromotionEntity;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Convierte promociones en las respuestas administrativas y publicas. Siempre dentro de una transaccion. */
@Component
public class PromotionMapper {

    private final Clock clock;

    public PromotionMapper(@Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.clock = clock;
    }

    public PromotionResponseDTO toResponse(PromotionEntity promotion) {
        CampaignEntity campaign = promotion.getCampaign();

        List<PromotionResponseDTO.Variant> variants = promotion.getVariants().stream()
                .map(row -> {
                    ProductVariantEntity variant = row.getVariant();
                    return new PromotionResponseDTO.Variant(
                            variant.getExternalId(),
                            variant.getProduct().getExternalId(),
                            variant.getProduct().getName(),
                            variant.getAttribute(),
                            variant.getPrice(),
                            row.getFixedPrice(),
                            isParticipating(variant));
                })
                .toList();

        List<PromotionResponseDTO.Scope> scopes = promotion.getScopes().stream()
                .map(scope -> switch (scope.getScopeType()) {
                    case PRODUCT -> new PromotionResponseDTO.Scope(scope.getScopeType(), scope.getProduct().getExternalId(),
                            scope.getProduct().getName());
                    case CATEGORY -> new PromotionResponseDTO.Scope(scope.getScopeType(), scope.getCategory().getExternalId(),
                            scope.getCategory().getName());
                    case BRAND -> new PromotionResponseDTO.Scope(scope.getScopeType(), scope.getBrand().getExternalId(),
                            scope.getBrand().getName());
                })
                .toList();

        return new PromotionResponseDTO(
                promotion.getExternalId(),
                promotion.getName(),
                promotion.getType(),
                promotion.getDiscountValue(),
                promotion.getBuyQty(),
                promotion.getPayQty(),
                detailOf(promotion),
                promotion.getStartAt(),
                promotion.getEndAt(),
                promotion.isActive(),
                PromotionStatus.of(promotion.isActive(), promotion.getStartAt(), promotion.getEndAt(),
                        LocalDateTime.now(clock)),
                campaign == null ? null : campaign.getExternalId(),
                campaign == null ? null : campaign.getName(),
                campaign == null ? null : campaign.getSlug(),
                scopes,
                variants,
                promotion.getCreatedAt(),
                promotion.getUpdatedAt());
    }

    /**
     * Version publica: solo las variantes que HOY reciben un descuento real. Devuelve null si no queda ninguna (la
     * promocion no se muestra). {@code onlyVariantId} limita el resultado a una variante.
     */
    public PublicPromotionDTO toPublic(PromotionEntity promotion, List<PromotionResolver.Match> matches, UUID onlyVariantId) {
        List<PublicPromotionDTO.Variant> variants = new ArrayList<>();

        for (PromotionResolver.Match match : matches) {
            ProductVariantEntity variant = match.variant();

            if (!isParticipating(variant)
                    || (onlyVariantId != null && !onlyVariantId.equals(variant.getExternalId()))) {
                continue;
            }

            PromotionRule rule = PromotionResolver.ruleOf(match);
            if (rule == null) {
                continue;
            }

            int quantity = promotion.getType() == PromotionType.BUY_X_PAY_Y ? promotion.getBuyQty() : 1;
            PriceQuote preview = PricingEngine.quote(new PriceLine(variant.getPrice(), null, null), quantity,
                    List.of(rule));

            if (preview.source() != PriceSource.PROMOTION) {
                continue;
            }

            variants.add(new PublicPromotionDTO.Variant(
                    variant.getExternalId(),
                    variant.getProduct().getExternalId(),
                    variant.getProduct().getName(),
                    variant.getAttribute(),
                    variant.getPrice(),
                    quantity,
                    preview.originalTotal(),
                    preview.finalTotal(),
                    preview.discountAmount()));
        }

        if (variants.isEmpty()) {
            return null;
        }

        CampaignEntity campaign = promotion.getCampaign();

        return new PublicPromotionDTO(
                promotion.getExternalId(),
                promotion.getName(),
                promotion.getType(),
                detailOf(promotion),
                promotion.getStartAt(),
                promotion.getEndAt(),
                campaign == null ? null : campaign.getSlug(),
                variants);
    }

    /** Texto corto de la ventaja ("20 %", "$ 500 menos por unidad", "Precio promocional", "2x1"). */
    public static String detailOf(PromotionEntity promotion) {
        return switch (promotion.getType()) {
            case PERCENT_OFF -> promotion.getDiscountValue().stripTrailingZeros().toPlainString() + " %";
            case AMOUNT_OFF -> "$ " + promotion.getDiscountValue().stripTrailingZeros().toPlainString()
                    + " menos por unidad";
            case FIXED_PRICE -> "Precio promocional";
            case BUY_X_PAY_Y -> promotion.getBuyQty() + "x" + promotion.getPayQty();
        };
    }

    /** Solo las variantes activas de productos activos participan. */
    static boolean isParticipating(ProductVariantEntity variant) {
        return Boolean.TRUE.equals(variant.getActive()) && variant.getProduct().isActive();
    }
}
