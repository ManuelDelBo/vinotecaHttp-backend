package com.utn.vinoteca.features.payment.dto;

import com.utn.vinoteca.features.payment.entity.ReviewDecision;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Una resolucion registrada. {@code currentState} es el estado de hoy del pago, que pudo cambiar despues. */
public record PaymentEventDTO(
        Long id,
        UUID orderId,
        String orderNumber,
        String customer,
        BigDecimal amount,
        ReviewDecision decision,
        String reason,
        String reviewer,
        LocalDateTime reviewedAt,
        LocalDateTime declaredAt,
        String currentState
) {
}
