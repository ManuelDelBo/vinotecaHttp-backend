package com.utn.corralon.features.cost;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Cuentas del costo promedio ponderado. Los costos se guardan con 4 decimales e incluyen IVA. */
public final class CostCalculator {

    public static final int SCALE = 4;

    private CostCalculator() {
    }

    /**
     * (stock x promedio + cantidad x costo) / (stock + cantidad). Sin stock previo el promedio es el costo que entra.
     */
    public static BigDecimal weightedAverage(int stock, BigDecimal average, int quantity, BigDecimal unitCost) {
        if (stock == 0) {
            return unitCost.setScale(SCALE, RoundingMode.HALF_UP);
        }

        return average.multiply(BigDecimal.valueOf(stock))
                .add(unitCost.multiply(BigDecimal.valueOf(quantity)))
                .divide(BigDecimal.valueOf((long) stock + quantity), SCALE, RoundingMode.HALF_UP);
    }
}
