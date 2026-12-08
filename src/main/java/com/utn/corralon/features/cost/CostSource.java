package com.utn.corralon.features.cost;

/** De donde sale un costo. Un costo desconocido no tiene origen: las dos columnas quedan en NULL. */
public enum CostSource {
    /** 65 % del precio de lista, asignado por la migracion V11 a las variantes que ya existian. */
    ESTIMATED_INITIAL_COST,
    /** Costo inicial informado al crear la variante. */
    DECLARED,
    /** Solo recepciones de compra. */
    PURCHASE,
    /** Promedio que combina compras con una estimacion o un costo informado. */
    MIXED;

    /** Origen de un promedio que combina unidades de dos origenes. */
    public static CostSource combine(CostSource first, CostSource second) {
        return first == second ? first : MIXED;
    }
}
