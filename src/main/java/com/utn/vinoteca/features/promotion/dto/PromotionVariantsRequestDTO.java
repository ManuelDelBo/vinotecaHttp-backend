package com.utn.vinoteca.features.promotion.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** Variantes a sumar (o a las que actualizar el precio fijo) en una promocion. */
public record PromotionVariantsRequestDTO(@NotEmpty @Valid List<PromotionVariantRequestDTO> variants) {
}
