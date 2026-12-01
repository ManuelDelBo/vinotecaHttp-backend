package com.utn.corralon.features.pricing.engine;

import java.math.BigDecimal;

/**
 * Una promocion ya resuelta para una variante (el motor no sabe de bases de datos ni de fechas: quien la
 * entrega garantiza que esta vigente y que aplica a esa variante).
 *
 * @param id          identificador de la promocion (solo se usa para desempatar y para el historial); puede ser nulo en pruebas
 * @param name        nombre para mostrar
 * @param type        tipo
 * @param value       porcentaje (PERCENT_OFF) o importe por unidad (AMOUNT_OFF); nulo en los demas tipos
 * @param buyQty      unidades que se llevan (BUY_X_PAY_Y)
 * @param payQty      unidades que se pagan (BUY_X_PAY_Y)
 * @param fixedPrice  precio fijo por unidad de ESTA variante (FIXED_PRICE)
 */
public record PromotionRule(
        Long id,
        String name,
        PromotionType type,
        BigDecimal value,
        Integer buyQty,
        Integer payQty,
        BigDecimal fixedPrice) {

    public PromotionRule {
        if (type == null) {
            throw new IllegalArgumentException("El tipo de promocion es obligatorio.");
        }

        switch (type) {
            case PERCENT_OFF -> {
                if (value == null || value.signum() <= 0 || value.compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new IllegalArgumentException("El porcentaje debe ser mayor que 0 y hasta 100.");
                }
            }
            case AMOUNT_OFF -> {
                if (value == null || value.signum() <= 0) {
                    throw new IllegalArgumentException("El importe a descontar debe ser mayor que 0.");
                }
            }
            case FIXED_PRICE -> {
                if (fixedPrice == null || fixedPrice.signum() <= 0) {
                    throw new IllegalArgumentException("El precio fijo debe ser mayor que 0.");
                }
            }
            case BUY_X_PAY_Y -> {
                if (buyQty == null || payQty == null || payQty < 1 || payQty >= buyQty) {
                    throw new IllegalArgumentException(
                            "En una promocion X por Y, se paga al menos 1 unidad y menos de las que se llevan.");
                }
            }
        }
    }

    public static PromotionRule percentOff(Long id, String name, BigDecimal percent) {
        return new PromotionRule(id, name, PromotionType.PERCENT_OFF, percent, null, null, null);
    }

    public static PromotionRule amountOff(Long id, String name, BigDecimal amountPerUnit) {
        return new PromotionRule(id, name, PromotionType.AMOUNT_OFF, amountPerUnit, null, null, null);
    }

    public static PromotionRule fixedPrice(Long id, String name, BigDecimal pricePerUnit) {
        return new PromotionRule(id, name, PromotionType.FIXED_PRICE, null, null, null, pricePerUnit);
    }

    public static PromotionRule buyXPayY(Long id, String name, int buy, int pay) {
        return new PromotionRule(id, name, PromotionType.BUY_X_PAY_Y, null, buy, pay, null);
    }

    /** Texto corto de la ventaja, para insignias, carrito, pedido y correo: "20 %", "3x2", "Precio fijo"... */
    public String detail() {
        return switch (type) {
            case PERCENT_OFF -> value.stripTrailingZeros().toPlainString() + " %";
            case AMOUNT_OFF -> "$ " + value.stripTrailingZeros().toPlainString() + " menos por unidad";
            case FIXED_PRICE -> "Precio promocional";
            case BUY_X_PAY_Y -> buyQty + "x" + payQty;
        };
    }
}
