package com.utn.vinoteca.features.payment.mercadopago;

import java.time.LocalDateTime;

/** Adonde mandar al cliente y hasta cuando sirve. */
public record MercadoPagoCheckoutDTO(String checkoutUrl, LocalDateTime expiresAt) {
}
