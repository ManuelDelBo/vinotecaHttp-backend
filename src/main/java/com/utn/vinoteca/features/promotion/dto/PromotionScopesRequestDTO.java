package com.utn.vinoteca.features.promotion.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** Alcances dinamicos a asociar a una promocion. */
public record PromotionScopesRequestDTO(@NotEmpty @Valid List<PromotionScopeRequestDTO> scopes) {
}
