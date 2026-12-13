package com.utn.vinoteca.features.order.dto;

/**
 * Hay un cobro de Mercado Pago de este pedido esperando una decision de la vinoteca: no hay que volver a pagar.
 * RECEIVED: el cobro llego a la cuenta de la tienda. VERIFYING: Mercado Pago informo un cobro que todavia no se pudo
 * validar.
 */
public enum PaymentReviewState {
    RECEIVED, VERIFYING
}
