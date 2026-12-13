package com.utn.vinoteca.features.pricing.engine;

import java.math.BigDecimal;

/**
 * Precios de catalogo de una variante: lo unico que el motor necesita saber de ella.
 *
 * @param retailPrice      precio minorista (obligatorio)
 * @param wholesalePrice   precio mayorista (opcional)
 * @param wholesaleMinQty  cantidad desde la que rige el mayorista (opcional)
 */
public record PriceLine(BigDecimal retailPrice, BigDecimal wholesalePrice, Integer wholesaleMinQty) {

    public PriceLine {
        if (retailPrice == null || retailPrice.signum() < 0) {
            throw new IllegalArgumentException("El precio minorista es obligatorio y no puede ser negativo.");
        }
    }

    boolean wholesaleAppliesTo(int quantity) {
        return wholesalePrice != null && wholesaleMinQty != null && quantity >= wholesaleMinQty;
    }
}
