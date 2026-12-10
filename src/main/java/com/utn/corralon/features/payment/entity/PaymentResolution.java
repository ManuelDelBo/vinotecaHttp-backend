package com.utn.corralon.features.payment.entity;

/** Resultado de intentar aprobar o rechazar un pago. */
public enum PaymentResolution {
    /** Se aplico el cambio. */
    APPLIED,
    /** Ya estaba asi (aviso repetido): no se hizo nada. */
    ALREADY_APPLIED,
    /**
     * Llego tarde (pedido cancelado o vencido, intento ya dado de baja, o rechazo de un pago ya aprobado): no se toco el pedido ni el stock.
     * Si hubo dinero, hay que revisarlo a mano.
     */
    TOO_LATE
}
