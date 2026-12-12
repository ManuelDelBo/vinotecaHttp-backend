package com.utn.corralon.features.payment.mercadopago;

/** Estado de NUESTRO pedido de order, no el que informa Mercado Pago. */
public enum MercadoPagoOrderStatus {
    /** Se esta pidiendo. */
    CREATING,
    /** Creada y con enlace: es la que se reutiliza. */
    READY,
    /** No se sabe si se creo (corte o error del proveedor): se repite con la misma clave de idempotencia. */
    UNCONFIRMED,
    /** Mercado Pago no la creo o devolvio algo invalido. */
    FAILED,
    /** Reemplazada: vencio, cambio el pedido o quedo a medias. */
    SUPERSEDED
}
