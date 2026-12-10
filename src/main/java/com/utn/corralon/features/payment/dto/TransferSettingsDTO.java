package com.utn.corralon.features.payment.dto;

import java.time.LocalDateTime;

/** Datos de cobro vigentes, para la gestion interna. Sin configurar: configured = false y el resto en null. */
public record TransferSettingsDTO(
        boolean configured,
        String holder,
        String bank,
        String cbu,
        String alias,
        String whatsapp,
        LocalDateTime updatedAt
) {
}
