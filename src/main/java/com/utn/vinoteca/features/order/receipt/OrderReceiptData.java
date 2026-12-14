package com.utn.vinoteca.features.order.receipt;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Datos de un comprobante de compra. Todo lo historico sale de las copias guardadas en el pedido y el pago; un valor
 * {@code null} significa que ese dato no se guardo en su momento y el comprobante lo informa como no disponible.
 */
public record OrderReceiptData(
        UUID orderExternalId,
        LocalDateTime purchasedAt,
        LocalDateTime confirmedAt,
        String customerName,
        String customerEmail,
        String paymentMethod,
        Delivery delivery,
        List<Line> lines,
        BigDecimal itemsOriginalTotal,
        BigDecimal discountTotal,
        BigDecimal amountPaid
) {

    /** @param address direccion guardada en el pedido; null en retiro en el local o si no se guardo. */
    public record Delivery(boolean toAddress, String address) {
    }

    /**
     * @param originalUnitPrice precio de lista unitario (null en lineas sin desglose)
     * @param recordedUnitPrice precio unitario registrado; solo se muestra cuando no hay precio de lista
     * @param promotion         texto comercial del descuento; nunca el nombre interno de la promocion
     */
    public record Line(
            String productName,
            String variant,
            int quantity,
            BigDecimal originalUnitPrice,
            BigDecimal recordedUnitPrice,
            BigDecimal discount,
            BigDecimal subtotal,
            String promotion
    ) {
    }

    /** El mismo numero corto que ven el cliente y el personal en la aplicacion. */
    public String orderNumber() {
        return orderExternalId.toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT);
    }
}
