package com.utn.vinoteca.features.order.dto;

import jakarta.validation.constraints.Size;

/** Cuerpo opcional de la cancelacion. El motivo solo lo usa el personal. */
public record OrderCancellationDTO(
        @Size(max = 255, message = "El motivo admite hasta 255 caracteres") String reason
) {
}
