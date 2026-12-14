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

    /** {@code informed}: lo que informo Mercado Pago, si hace falta mostrarlo (la moneda). */
    static String detail(String mismatch, String informed) {
        return PREFIX + mismatch + (informed == null || informed.isBlank() ? "" : ":" + informed);
    }

    /** "referencia", "cuenta", "aplicacion", "moneda" o "importe"; vacio si coincidio. */
    static String of(String detail) {
        if (detail == null || !detail.startsWith(PREFIX)) {
            return "";
        }
        String mismatch = detail.substring(PREFIX.length());
        int end = mismatch.indexOf(':');
        return end < 0 ? mismatch : mismatch.substring(0, end);
    }

    /** Lo que informo Mercado Pago, o null. */
    static String informed(String detail) {
        int end = of(detail).isEmpty() ? -1 : detail.indexOf(':');
        return end < 0 ? null : detail.substring(end + 1);
    }

    static boolean isUnverified(String detail) {
        return UNVERIFIED.contains(of(detail));
    }
}
