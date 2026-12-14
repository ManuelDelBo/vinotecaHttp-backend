package com.utn.vinoteca.features.payment.mercadopago;

/** {@code inProgress}: Mercado Pago informa un pago en proceso. No confirma nada. */
public record MercadoPagoSyncDTO(boolean inProgress) {
}
