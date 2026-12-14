package com.utn.vinoteca.features.payment.dto;

import com.utn.vinoteca.features.order.enums.OrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Una alerta de pago para el personal. Los datos del pedido y del cliente vienen vacios si lo informado por Mercado Pago
 * no se pudo asociar a ningun pedido. {@code attempts}: los intentos de Mercado Pago del pedido, con lo ultimo que se
 * supo de cada uno.
 */
public record PaymentAlertDTO(
        UUID notificationId,
        String message,
        LocalDateTime createdAt,
        boolean read,
        UUID orderId,
        String orderNumber,
        String customer,
        String customerEmail,
        OrderStatus orderStatus,
        List<Attempt> attempts
) {
    public record Attempt(String mpOrderId, BigDecimal amount, String currency, String mpStatus,
                          String mpStatusDetail, LocalDateTime checkedAt) {
    }
}
