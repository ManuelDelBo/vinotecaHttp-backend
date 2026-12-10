package com.utn.corralon.features.order.util;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Politica unica de vencimiento de pedidos pendientes de pago.
 */
public final class OrderExpirationPolicy {

    public static final Duration PAYMENT_WINDOW = Duration.ofMinutes(60);

    /**
     * Cantidad maxima de pedidos pendientes de pago que un cliente puede
     * tener a la vez. Cada uno retiene stock hasta que se paga, se cancela o
     * vence.
     */
    public static final int MAX_PENDING_ORDERS = 2;

    private OrderExpirationPolicy() {
    }

    /** Plazo para transferir, contado desde la creacion del pedido. */
    public static final Duration TRANSFER_WINDOW = Duration.ofHours(24);

    public static LocalDateTime calculateTransferExpiresAt(LocalDateTime createdAt) {
        return createdAt.plus(TRANSFER_WINDOW);
    }

    public static LocalDateTime calculateExpiresAt(LocalDateTime createdAt) {
        return createdAt.plus(PAYMENT_WINDOW);
    }
}
