package com.utn.vinoteca.features.stats.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Cuentas comunes: importes y porcentajes con 2 decimales. */
public final class StatsMath {

    private StatsMath() {
    }

    public static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    /** part sobre total, en %; null si el total es cero. */
    public static BigDecimal percent(BigDecimal part, BigDecimal total) {
        if (part == null || total == null || total.signum() == 0) {
            return null;
        }
        return part.multiply(BigDecimal.valueOf(100)).divide(total, 2, RoundingMode.HALF_UP);
    }

    /** Variacion contra el periodo anterior; null si antes no habia nada (no hay base de comparacion). */
    public static BigDecimal change(BigDecimal current, BigDecimal previous) {
        if (current == null || previous == null || previous.signum() == 0) {
            return null;
        }
        return percent(current.subtract(previous), previous);
    }

    public static BigDecimal change(long current, long previous) {
        return change(BigDecimal.valueOf(current), BigDecimal.valueOf(previous));
    }
}
