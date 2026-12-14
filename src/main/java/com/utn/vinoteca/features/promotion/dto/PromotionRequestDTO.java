package com.utn.vinoteca.features.promotion.dto;

import com.utn.vinoteca.features.pricing.engine.PromotionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Alta o edicion de una promocion. Las fechas son hora de Argentina (sin zona).
 *
 * @param discountValue porcentaje (PERCENT_OFF) o importe por unidad (AMOUNT_OFF); nulo en los demas tipos
 * @param buyQty        unidades que se llevan (BUY_X_PAY_Y)
 * @param payQty        unidades que se pagan (BUY_X_PAY_Y)
 * @param campaignId    campana (ID externo); nulo = promocion independiente
 * @param variants      solo en el alta: variantes puntuales iniciales (la edicion no las toca: tienen sus propios endpoints)
 * @param scopes        solo en el alta: productos, categorias o marcas completos (idem; no admite FIXED_PRICE)
 */
public record PromotionRequestDTO(
        @NotBlank @Size(max = 255) String name,
        @NotNull PromotionType type,
        BigDecimal discountValue,
        Integer buyQty,
        Integer payQty,
        @NotNull LocalDateTime startAt,
        @NotNull LocalDateTime endAt,
        UUID campaignId,
        @Valid List<PromotionVariantRequestDTO> variants,
        @Valid List<PromotionScopeRequestDTO> scopes) {
}
