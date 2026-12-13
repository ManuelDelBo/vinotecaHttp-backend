package com.utn.vinoteca.features.payment.mercadopago;

/** Que se concluyo de una order de Mercado Pago despues de consultarla. */
public enum MercadoPagoVerdict {
    /** Aprobada y aplicada al pedido (ahora o antes). */
    PAID,
    /** Mercado Pago la cobro pero no se puede aplicar (pedido cancelado, vencido, otro medio): se aviso al personal. */
    PAID_NOT_APPLIED,
    /** Termino sin cobrar: fallida, cancelada, vencida o devuelta. */
    CLOSED,
    /** Abierta y sin ningun intento de pago: se puede cancelar con certeza. */
    OPEN,
    /** Hay un pago en curso, o no se reconoce el estado: no se cancela nada. */
    IN_FLIGHT,
    /** No coincide con nuestro pedido (referencia, importe, moneda o cuenta): no se aplica y se aviso. */
    REVIEW,
    /** No es una order nuestra. */
    UNKNOWN_ORDER,
    /** La respuesta es mas vieja que lo ya guardado: se ignora. */
    STALE
}
