package com.utn.corralon.features.promotion.dto;

import com.utn.corralon.features.promotion.entity.PromotionScopeType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Un alcance dinamico a asociar o quitar.
 *
 * @param type     PRODUCT, CATEGORY o BRAND
 * @param targetId ID externo del producto, la categoria o la marca
 */
public record PromotionScopeRequestDTO(@NotNull PromotionScopeType type, @NotNull UUID targetId) {
}
