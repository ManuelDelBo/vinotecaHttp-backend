package com.utn.corralon.features.payment.dto;

import com.utn.corralon.features.payment.entity.PaymentMethod;
import com.utn.corralon.features.payment.entity.ReviewDecision;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Una operacion de pago vista por el personal. {@code state}: PENDING, APPROVED, REJECTED, CANCELLED o EXPIRED.
 * {@code reviews} solo viene en el detalle.
 */
public record PaymentOperationDTO(
        UUID orderId,
        String orderNumber,
        String customer,
        String customerEmail,
        PaymentMethod paymentMethod,
        BigDecimal amount,
        String state,
        LocalDateTime createdAt,
        LocalDateTime declaredAt,
        LocalDateTime expiresAt,
        LocalDateTime approvedAt,
        boolean resolvable,
        LocalDateTime cancelledAt,
        String cancellationReason,
        List<Review> reviews
) {
    public record Review(ReviewDecision decision, String reason, String reviewer, LocalDateTime reviewedAt,
                         LocalDateTime declaredAt) {
    }
}
