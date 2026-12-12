package com.utn.corralon.features.payment.entity;

public enum ReviewDecision {
    CONFIRMED,
    REJECTED,
    /** El personal cancelo el pedido: no es un rechazo de la transferencia. */
    CANCELLED
}
