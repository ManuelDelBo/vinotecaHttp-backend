package com.utn.vinoteca.features.pricing.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Motor de precios: funcion pura (sin base de datos, sin reloj, sin estado). Es el UNICO lugar donde se decide el
 * precio de una linea, y lo usan el catalogo, el carrito, la vista previa de invitado y el checkout.
 *
 * Para la cantidad {@code n} de una variante se calcula el costo total de cada alternativa y gana la MENOR:
 *
 * <pre>
 *   minorista        n x precio
 *   mayorista        n x precio mayorista            (si n >= cantidad minima mayorista)
 *   porcentaje       n x precio x (1 - p/100)
 *   importe fijo     n x max(precio - importe, 0)    (importe por unidad)
 *   precio fijo      n x precio fijo de la variante
 *   X por Y          (n div X x Y + n mod X) x precio
 * </pre>
 *
 * Reglas:
 * <ul>
 *   <li>Las alternativas NO se acumulan: ni entre promociones ni con el mayorista.</li>
 *   <li>No hay prioridades configurables: prevalece el menor importe final para el cliente. Como el minorista tambien
 *       compite, el cliente nunca paga mas que el precio de lista.</li>
 *   <li>Una promocion que no mejora el precio de lista (por ejemplo 3x2 con una sola unidad) no se aplica.</li>
 *   <li>Desempate (mismo importe final), siempre igual: primero una promocion, luego el mayorista, luego el
 *       minorista; entre promociones, la de menor id (la mas antigua).</li>
 *   <li>Redondeo: HALF_UP a 2 decimales sobre el total de la linea, no unidad por unidad.</li>
 * </ul>
 */
public final class PricingEngine {

    private static final int SCALE = 2;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PricingEngine() {
    }

    public static PriceQuote quote(PriceLine line, int quantity, List<PromotionRule> promotions) {
        if (line == null) {
            throw new IllegalArgumentException("La linea de precios es obligatoria.");
        }

        if (quantity < 1) {
            throw new IllegalArgumentException("La cantidad minima es 1.");
        }

        BigDecimal retail = money(line.retailPrice());
        BigDecimal originalTotal = money(retail.multiply(BigDecimal.valueOf(quantity)));

        List<Candidate> candidates = new ArrayList<>();
        candidates.add(new Candidate(originalTotal, PriceSource.RETAIL, null));

        if (line.wholesaleAppliesTo(quantity)) {
            candidates.add(new Candidate(
                    money(line.wholesalePrice().multiply(BigDecimal.valueOf(quantity))),
                    PriceSource.WHOLESALE,
                    null));
        }

        if (promotions != null) {
            for (PromotionRule promotion : promotions) {
                if (promotion == null) {
                    continue;
                }

                BigDecimal total = promotionTotal(promotion, retail, quantity);

                // Una promocion que no mejora el precio de lista no se "aplica": ni 3x2 con una sola unidad, ni un
                // precio fijo igual o mayor al minorista. Asi nunca se informa una promocion con descuento cero.
                if (total.compareTo(originalTotal) < 0) {
                    candidates.add(new Candidate(total, PriceSource.PROMOTION, promotion));
                }
            }
        }

        Candidate best = candidates.stream().min(Candidate.ORDER).orElseThrow();

        return new PriceQuote(
                quantity,
                retail,
                originalTotal,
                best.total(),
                originalTotal.subtract(best.total()),
                best.source(),
                best.promotion());
    }

    /** Costo total de {@code quantity} unidades con la promocion (el precio de lista es el minorista). */
    static BigDecimal promotionTotal(PromotionRule promotion, BigDecimal retail, int quantity) {
        BigDecimal units = BigDecimal.valueOf(quantity);

        return switch (promotion.type()) {
            case PERCENT_OFF -> money(retail.multiply(units)
                    .multiply(HUNDRED.subtract(promotion.value()))
                    .divide(HUNDRED, SCALE, RoundingMode.HALF_UP));
            case AMOUNT_OFF -> money(retail.subtract(promotion.value()).max(BigDecimal.ZERO).multiply(units));
            case FIXED_PRICE -> money(promotion.fixedPrice().multiply(units));
            case BUY_X_PAY_Y -> {
                long payableUnits = (long) (quantity / promotion.buyQty()) * promotion.payQty()
                        + quantity % promotion.buyQty();
                yield money(retail.multiply(BigDecimal.valueOf(payableUnits)));
            }
        };
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }

    private record Candidate(BigDecimal total, PriceSource source, PromotionRule promotion) {

        /** Menor total; a igual total: promocion, mayorista, minorista; y entre promociones, el menor id. */
        static final Comparator<Candidate> ORDER = Comparator
                .comparing(Candidate::total)
                .thenComparingInt(candidate -> switch (candidate.source()) {
                    case PROMOTION -> 0;
                    case WHOLESALE -> 1;
                    case RETAIL -> 2;
                })
                .thenComparingLong(candidate -> candidate.promotion() != null && candidate.promotion().id() != null
                        ? candidate.promotion().id()
                        : Long.MAX_VALUE);
    }
}
