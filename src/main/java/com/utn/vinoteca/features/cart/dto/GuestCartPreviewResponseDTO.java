package com.utn.vinoteca.features.cart.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/** Carrito de invitado calculado con precios y disponibilidad actuales. No guarda nada. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GuestCartPreviewResponseDTO {
    /** Misma forma que el carrito de la cuenta (sin ids propios). */
    private CartResponseDTO cart;
    /** Variantes enviadas que ya no existen: no estan en {@code cart}. */
    private List<UUID> unknownVariantIds;
}
