package com.utn.vinoteca.features.promotion.dto;

import com.utn.vinoteca.features.pricing.engine.PromotionType;
import com.utn.vinoteca.features.promotion.entity.PromotionScopeType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Promocion para la administracion. */
public record PromotionResponseDTO(
        UUID id,
        String name,
        PromotionType type,
        BigDecimal discountValue,
        Integer buyQty,
        Integer payQty,
        /** Texto corto de la ventaja: "20 %", "2x1", "Precio promocional"... */
        String detail,
        LocalDateTime startAt,
        LocalDateTime endAt,
        boolean active,
        PromotionStatus status,
        UUID campaignId,
        String campaignName,
        String campaignSlug,
        /** Alcances dinamicos: productos, categorias y marcas completos. */
        List<Scope> scopes,
        /** Variantes puntuales. */
        List<Variant> variants,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public record Scope(PromotionScopeType type, UUID targetId, String targetName) {
    }

    /**
     * @param participating true si hoy la variante puede recibir la promocion (variante y producto activos)
     */
    public record Variant(
            UUID variantId,
            UUID productId,
            String productName,
            String attribute,
            BigDecimal price,
            BigDecimal fixedPrice,
            boolean participating) {
    }
}
