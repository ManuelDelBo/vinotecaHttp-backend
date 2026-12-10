package com.utn.corralon.features.payment.entity;

public enum PaymentMethod {
    // CREDIT_CARD, DEBIT_CARD y CASH eran pagos simulados: se conservan para leer el historial, no se ofrecen.
    CREDIT_CARD,
    DEBIT_CARD,
    CASH,
    TRANSFER,
    MERCADO_PAGO;

    /** Si se puede elegir con el endpoint generico. Mercado Pago tiene su propio camino (Checkout Pro). */
    public boolean isAvailableForNewPayments() {
        return this == TRANSFER;
    }
}
