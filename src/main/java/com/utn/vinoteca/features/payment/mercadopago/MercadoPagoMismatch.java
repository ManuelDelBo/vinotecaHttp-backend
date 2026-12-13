package com.utn.vinoteca.features.payment.mercadopago;

import java.util.Set;

/**
 * Lo que puede no coincidir entre la order de Mercado Pago y el pedido. Queda anotado en el detalle del intento hasta que
 * una consulta vuelva a coincidir.
 */
final class MercadoPagoMismatch {

    private static final String PREFIX = "mismatch_";

    /** Con alguno de estos no se sabe si el dinero es de este pedido o llego a la cuenta de la tienda. */
    private static final Set<String> UNVERIFIED = Set.of("referencia", "cuenta", "aplicacion");

    private MercadoPagoMismatch() {
    }

    static String detail(String mismatch) {
        return PREFIX + mismatch;
    }

    /** "referencia", "cuenta", "aplicacion", "moneda" o "importe"; vacio si coincidio. */
    static String of(String detail) {
        return detail != null && detail.startsWith(PREFIX) ? detail.substring(PREFIX.length()) : "";
    }

    static boolean isUnverified(String detail) {
        return UNVERIFIED.contains(of(detail));
    }
}
