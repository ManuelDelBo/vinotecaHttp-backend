package com.utn.corralon.exception;

import java.math.BigDecimal;

/** El total vigente del carrito ya no es el que el cliente estaba viendo: no se creo ningun pedido. */
public class CheckoutPriceChangedException extends RuntimeException {

    public static final String CODE = "CHECKOUT_PRICE_CHANGED";

    private final BigDecimal expectedTotal;
    private final BigDecimal currentTotal;

    public CheckoutPriceChangedException(BigDecimal expectedTotal, BigDecimal currentTotal) {
        super("Los precios cambiaron: el total era " + expectedTotal.toPlainString()
                + " y ahora es " + currentTotal.toPlainString() + ". Revisá tu carrito y volvé a confirmar.");
        this.expectedTotal = expectedTotal;
        this.currentTotal = currentTotal;
    }

    public BigDecimal getExpectedTotal() {
        return expectedTotal;
    }

    public BigDecimal getCurrentTotal() {
        return currentTotal;
    }
}
