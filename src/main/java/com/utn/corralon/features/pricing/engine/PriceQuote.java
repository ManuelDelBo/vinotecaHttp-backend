package com.utn.corralon.features.pricing.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Resultado del calculo de UNA linea (una variante con su cantidad). Todos los importes tienen 2 decimales.
 *
 * Siempre se cumple: {@code originalTotal - discountAmount = finalTotal}. El total final es la fuente de verdad: con
 * promociones X por Y el precio unitario efectivo puede no ser exacto (3 unidades con 2x1 a $10.000 = $20.000).
 *
 * @param quantity           unidades de la linea
 * @param originalUnitPrice  precio minorista de lista
 * @param originalTotal      {@code originalUnitPrice x quantity}
 * @param finalTotal         lo que paga el cliente por la linea
 * @param discountAmount     {@code originalTotal - finalTotal} (nunca negativo)
 * @param source             origen del precio final
 * @param promotion          promocion aplicada (solo si {@code source == PROMOTION})
 */
public record PriceQuote(
        int quantity,
        BigDecimal originalUnitPrice,
        BigDecimal originalTotal,
        BigDecimal finalTotal,
        BigDecimal discountAmount,
        PriceSource source,
        PromotionRule promotion) {

    /** Precio unitario efectivo (total final / cantidad, 2 decimales). Es referencial cuando hay promociones X por Y. */
    public BigDecimal effectiveUnitPrice() {
        return finalTotal.divide(BigDecimal.valueOf(quantity), 2, RoundingMode.HALF_UP);
    }

    public boolean hasDiscount() {
        return discountAmount.signum() > 0;
    }
}
