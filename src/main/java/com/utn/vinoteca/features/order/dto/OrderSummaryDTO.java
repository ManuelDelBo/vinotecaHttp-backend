package com.utn.vinoteca.features.order.dto;

import com.utn.vinoteca.features.order.enums.OrderStatus;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
public class OrderSummaryDTO {

    private UUID externalId;

    private BigDecimal total;

    private OrderStatus status;

    private LocalDateTime createdAt;

    // Hasta cuando se puede pagar, si el pedido esta pendiente.
    private LocalDateTime expiresAt;

    // Cobro de Mercado Pago en revision, o null. Mientras este, la cancelacion no es definitiva ni se paga de nuevo.
    private PaymentReviewState paymentReview;

}
