package com.utn.vinoteca.features.promotion.dto;

import com.utn.vinoteca.features.pricing.engine.PromotionType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Promocion vigente para el publico. Solo muestra variantes que HOY reciben un descuento real.
 *
 * Los importes de ejemplo de cada variante ("vista previa") salen del motor de precios con la cantidad que dispara la
 * promocion (la cantidad que se lleva en X por Y; una unidad en los demas tipos), comparando solo contra el precio
 * minorista: el precio final de una compra lo define siempre el carrito, que ademas compara con el mayorista y con
 * las demas promociones.
 */
public record PublicPromotionDTO(
        UUID id,
        String name,
        PromotionType type,
        String detail,
        LocalDateTime startAt,
        LocalDateTime endAt,
        /** Slug de la campana, o nulo si es independiente. */
        String campaignSlug,
        List<Variant> variants) {

    public record Variant(
            UUID variantId,
            UUID productId,
            String productName,
            String attribute,
            BigDecimal price,
            int previewQuantity,
            BigDecimal previewOriginalTotal,
            BigDecimal previewFinalTotal,
            BigDecimal previewDiscount) {
    }
}
