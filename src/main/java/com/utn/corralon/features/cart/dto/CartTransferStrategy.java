package com.utn.corralon.features.cart.dto;

/** Que hacer con el carrito que la cuenta ya tenia al transferir el carrito de invitado. */
public enum CartTransferStrategy {
    /** Suma las cantidades de las variantes repetidas y agrega las nuevas. */
    COMBINE,
    /** El carrito de la cuenta queda solo con lo del invitado. */
    REPLACE
}
