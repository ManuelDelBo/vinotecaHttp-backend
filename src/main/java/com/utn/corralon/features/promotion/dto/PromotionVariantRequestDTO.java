package com.utn.corralon.features.promotion.dto;

import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Una variante de la promocion.
 *
 * @param variantId  ID externo de la variante
 * @param fixedPrice precio promocional por unidad: obligatorio en FIXED_PRICE y debe omitirse en los demas tipos
 */
public record PromotionVariantRequestDTO(@NotNull UUID variantId, BigDecimal fixedPrice) {
}
