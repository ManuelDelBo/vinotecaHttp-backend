package com.utn.corralon.features.payment.mercadopago;

import lombok.Getter;

/** No se pudo iniciar el pago. El mensaje es para el cliente: sin detalles de la configuracion ni de la respuesta. */
@Getter
public class MercadoPagoUnavailableException extends RuntimeException {

    public enum Reason { NOT_AVAILABLE, COMMUNICATION, REJECTED, BAD_RESPONSE, NOT_FOUND }

    private final Reason reason;

    public MercadoPagoUnavailableException(Reason reason) {
        super(reason == Reason.NOT_AVAILABLE
                ? "Mercado Pago no está disponible en este momento."
                : "No pudimos iniciar el pago con Mercado Pago. Probá de nuevo en unos minutos.");
        this.reason = reason;
    }
}
