package com.utn.corralon.features.pricing.engine;

/** Tipos de promocion automatica que entiende el motor de precios. */
public enum PromotionType {

    /** Porcentaje de descuento sobre el precio minorista. */
    PERCENT_OFF,

    /** Importe fijo descontado POR UNIDAD del precio minorista. */
    AMOUNT_OFF,

    /** Precio promocional fijo por unidad (cada variante tiene el suyo). */
    FIXED_PRICE,

    /** Lleva X y paga Y (2x1 = 2,1; 3x2 = 3,2) sobre las unidades de la misma variante. */
    BUY_X_PAY_Y
}
