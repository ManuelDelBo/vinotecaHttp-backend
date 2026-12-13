package com.utn.vinoteca.features.cart.dto;

/** Que hacer si alguna linea del carrito de invitado no se puede transferir. */
public enum UnavailablePolicy {
    /** Atomico: si alguna linea no se puede transferir, no se cambia nada (409 con el detalle). */
    FAIL,
    /** Solo con autorizacion de la persona: se transfieren las disponibles y se informa el resto. */
    SKIP
}
