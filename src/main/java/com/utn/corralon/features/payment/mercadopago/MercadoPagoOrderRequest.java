package com.utn.corralon.features.payment.mercadopago;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Lo que se le informa a Mercado Pago: sin ningun dato del cliente. Importes y referencia salen del backend.
 *
 * @param idempotencyKey repetirla con el mismo contenido no crea otra order
 * @param expirationTime duracion ISO 8601 (Orders API no admite una fecha)
 */
public record MercadoPagoOrderRequest(UUID idempotencyKey, String externalReference, BigDecimal total, List<Item> items,
                                      String expirationTime) {

    /** Una linea del pedido: cantidad 1 y precio igual a su subtotal, para que la suma sea exacta. */
    public record Item(String code, String title, BigDecimal amount) {
    }
}
