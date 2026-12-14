package com.utn.vinoteca.features.payment.dto;

import com.utn.vinoteca.features.order.enums.OrderStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Un cobro de Mercado Pago que no se aplico solo. {@code paymentId} es el numero de la operacion en Mercado Pago.
 * {@code canAccept}: se puede aceptar como pago del pedido; si no, {@code resolution} dice como se resuelve. {@code stock} viene cuando el
 * pedido esta cancelado y hay que volver a reservar. {@code currency}, {@code mpStatus} y {@code mpStatusDetail} son lo que
 * informa Mercado Pago; {@code refundedAmount}, lo ya devuelto de este cobro.
 */
public record MercadoPagoCaseDTO(
        String paymentId,
        UUID orderId,
        String orderNumber,
        String customer,
        String customerEmail,
        BigDecimal chargedAmount,
        BigDecimal orderTotal,
        LocalDateTime receivedAt,
        OrderStatus orderStatus,
        String reason,
        String resolution,
        boolean canAccept,
        boolean stockAvailable,
        List<Item> stock,
        String currency,
        String mpStatus,
        String mpStatusDetail,
        BigDecimal refundedAmount
) {
    public record Item(String product, int required, int available) {
    }
}
