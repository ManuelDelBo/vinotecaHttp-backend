package com.utn.corralon.features.payment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Lo que el cliente necesita para transferir y avisar. */
public record TransferInstructionsDTO(
        UUID orderExternalId,
        String orderNumber,
        BigDecimal amount,
        String holder,
        String bank,
        String cbu,
        String alias,
        LocalDateTime expiresAt,
        String whatsappUrl,
        LocalDateTime declaredAt
) {
}
