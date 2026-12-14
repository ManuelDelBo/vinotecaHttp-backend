package com.utn.vinoteca.features.pricing.engine;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PricingEngineTest {

    private static final PriceLine WINE = new PriceLine(new BigDecimal("10000.00"), null, null);
    private static final PriceLine WINE_WITH_WHOLESALE =
            new PriceLine(new BigDecimal("10000.00"), new BigDecimal("8500.00"), 6);

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static PriceQuote quote(PriceLine line, int quantity, PromotionRule... promotions) {
        return PricingEngine.quote(line, quantity, List.of(promotions));
    }

    // ------------------------------------------------------------------ sin promociones

    @Test
    void retail_whenThereIsNothingBetter() {
        PriceQuote quote = quote(WINE, 3);

        assertThat(quote.source()).isEqualTo(PriceSource.RETAIL);
        assertThat(quote.originalTotal()).isEqualByComparingTo("30000.00");
        assertThat(quote.finalTotal()).isEqualByComparingTo("30000.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("0.00");
        assertThat(quote.hasDiscount()).isFalse();
        assertThat(quote.promotion()).isNull();
    }

    @Test
    void nullOrEmptyPromotionList_isTheSameAsNone() {
        assertThat(PricingEngine.quote(WINE, 2, null).finalTotal()).isEqualByComparingTo("20000.00");
        assertThat(PricingEngine.quote(WINE, 2, List.of()).finalTotal()).isEqualByComparingTo("20000.00");
    }

    @ParameterizedTest
    @CsvSource({"1,RETAIL,10000.00", "5,RETAIL,50000.00", "6,WHOLESALE,51000.00", "10,WHOLESALE,85000.00"})
    void wholesale_appliesFromTheMinimumQuantity(int quantity, PriceSource source, String total) {
        PriceQuote quote = quote(WINE_WITH_WHOLESALE, quantity);

        assertThat(quote.source()).isEqualTo(source);
        assertThat(quote.finalTotal()).isEqualByComparingTo(total);
    }

    @Test
    void wholesaleDiscount_isReportedAgainstTheRetailPrice() {
        PriceQuote quote = quote(WINE_WITH_WHOLESALE, 5 + 1);

        assertThat(quote.originalUnitPrice()).isEqualByComparingTo("10000.00");
        assertThat(quote.originalTotal()).isEqualByComparingTo("60000.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("9000.00");
    }

    @Test
    void wholesaleWithoutMinimumQuantity_isIgnored() {
        PriceLine incomplete = new PriceLine(d("100.00"), d("80.00"), null);

        assertThat(quote(incomplete, 1000).source()).isEqualTo(PriceSource.RETAIL);
    }

    // ------------------------------------------------------------------ cada tipo de promocion

    @Test
    void percentOff() {
        PriceQuote quote = quote(WINE, 3, PromotionRule.percentOff(1L, "20 por ciento", d("20")));

        assertThat(quote.source()).isEqualTo(PriceSource.PROMOTION);
        assertThat(quote.finalTotal()).isEqualByComparingTo("24000.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("6000.00");
        assertThat(quote.promotion().name()).isEqualTo("20 por ciento");
    }

    @Test
    void amountOff_isAppliedPerUnit() {
        PriceQuote quote = quote(WINE, 3, PromotionRule.amountOff(1L, "mil menos", d("1000")));

        assertThat(quote.finalTotal()).isEqualByComparingTo("27000.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("3000.00");
    }

    @Test
    void amountOff_neverGoesBelowZeroPerUnit() {
        PriceQuote quote = quote(new PriceLine(d("500.00"), null, null), 4,
                PromotionRule.amountOff(1L, "demasiado", d("900")));

        assertThat(quote.finalTotal()).isEqualByComparingTo("0.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("2000.00");
    }

    @Test
    void fixedPrice() {
        PriceQuote quote = quote(WINE, 2, PromotionRule.fixedPrice(1L, "precio unico", d("7000")));

        assertThat(quote.finalTotal()).isEqualByComparingTo("14000.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("6000.00");
    }

    @Test
    void fixedPriceAboveRetail_neverWins() {
        PriceQuote quote = quote(WINE, 2, PromotionRule.fixedPrice(1L, "caro", d("12000")));

        assertThat(quote.source()).isEqualTo(PriceSource.RETAIL);
        assertThat(quote.finalTotal()).isEqualByComparingTo("20000.00");
    }

    // ------------------------------------------------------------------ 2x1 y 3x2 por cantidad total

    @Test
    void twoForOne_threeUnitsAt10000_pay20000() {
        PriceQuote quote = quote(WINE, 3, PromotionRule.buyXPayY(1L, "Fin de semana", 2, 1));

        assertThat(quote.quantity()).isEqualTo(3);
        assertThat(quote.originalUnitPrice()).isEqualByComparingTo("10000.00");
        assertThat(quote.originalTotal()).isEqualByComparingTo("30000.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("10000.00");
        assertThat(quote.finalTotal()).isEqualByComparingTo("20000.00");
        assertThat(quote.source()).isEqualTo(PriceSource.PROMOTION);
        assertThat(quote.promotion().detail()).isEqualTo("2x1");
        // El unitario efectivo es referencial: el total de la linea es lo que vale.
        assertThat(quote.effectiveUnitPrice()).isEqualByComparingTo("6666.67");
    }

    @ParameterizedTest
    @CsvSource({
            // cantidad, unidades que se pagan con 2x1
            "1,1", "2,1", "3,2", "4,2", "5,3", "6,3", "7,4"
    })
    void twoForOne_chargesFullGroupsOnceAndTheRemainderInFull(int quantity, int paidUnits) {
        PriceQuote quote = quote(WINE, quantity, PromotionRule.buyXPayY(1L, "2x1", 2, 1));

        assertThat(quote.finalTotal()).isEqualByComparingTo(d("10000").multiply(BigDecimal.valueOf(paidUnits)));
    }

    @ParameterizedTest
    @CsvSource({"1,1", "2,2", "3,2", "4,3", "6,4", "7,5", "9,6"})
    void threeForTwo(int quantity, int paidUnits) {
        PriceQuote quote = quote(WINE, quantity, PromotionRule.buyXPayY(1L, "3x2", 3, 2));

        assertThat(quote.finalTotal()).isEqualByComparingTo(d("10000").multiply(BigDecimal.valueOf(paidUnits)));
    }

    @Test
    void buyXPayY_belowTheGroupSize_hasNoDiscountAndFallsBackToRetail() {
        PriceQuote quote = quote(WINE, 1, PromotionRule.buyXPayY(1L, "3x2", 3, 2));

        assertThat(quote.source()).isEqualTo(PriceSource.RETAIL);
        assertThat(quote.discountAmount()).isEqualByComparingTo("0.00");
    }

    // ------------------------------------------------------------------ comparacion y desempate

    @Test
    void picksTheLowestFinalAmountAmongSeveralPromotions() {
        PriceQuote quote = quote(WINE, 3,
                PromotionRule.percentOff(1L, "10 por ciento", d("10")),          // 27.000
                PromotionRule.buyXPayY(2L, "2x1", 2, 1),                          // 20.000
                PromotionRule.amountOff(3L, "dos mil menos", d("2000")));         // 24.000

        assertThat(quote.promotion().id()).isEqualTo(2L);
        assertThat(quote.finalTotal()).isEqualByComparingTo("20000.00");
    }

    @Test
    void theBestPromotionDependsOnTheQuantity() {
        PromotionRule percent = PromotionRule.percentOff(1L, "30 por ciento", d("30"));
        PromotionRule twoForOne = PromotionRule.buyXPayY(2L, "2x1", 2, 1);

        // 2 unidades: 30 % = 14.000 vs 2x1 = 10.000 -> gana 2x1
        assertThat(quote(WINE, 2, percent, twoForOne).promotion().id()).isEqualTo(2L);
        // 1 unidad: 30 % = 7.000 vs 2x1 = 10.000 -> gana el porcentaje
        assertThat(quote(WINE, 1, percent, twoForOne).promotion().id()).isEqualTo(1L);
    }

    @Test
    void wholesaleCompetesWithPromotions_theCheapestWins() {
        PromotionRule tenPercent = PromotionRule.percentOff(1L, "10 por ciento", d("10"));   // 6 un. = 54.000
        PromotionRule thirtyPercent = PromotionRule.percentOff(2L, "30 por ciento", d("30")); // 6 un. = 42.000

        // mayorista 6 x 8.500 = 51.000
        assertThat(quote(WINE_WITH_WHOLESALE, 6, tenPercent).source()).isEqualTo(PriceSource.WHOLESALE);
        assertThat(quote(WINE_WITH_WHOLESALE, 6, thirtyPercent).source()).isEqualTo(PriceSource.PROMOTION);
    }

    @Test
    void wholesaleAndPromotionsAreNeverCombined() {
        // 20 % sobre el mayorista (6 x 6.800 = 40.800) NO existe: o 20 % del minorista (48.000) o el mayorista (51.000).
        PriceQuote quote = quote(WINE_WITH_WHOLESALE, 6, PromotionRule.percentOff(1L, "20 por ciento", d("20")));

        assertThat(quote.finalTotal()).isEqualByComparingTo("48000.00");
        assertThat(quote.finalTotal()).isNotEqualByComparingTo("40800.00");
    }

    @Test
    void tie_betweenPromotionAndWholesale_prefersThePromotion() {
        // Mayorista 6 x 8.500 = 51.000 y 15 % de 60.000 = 51.000.
        PriceQuote quote = quote(WINE_WITH_WHOLESALE, 6, PromotionRule.percentOff(7L, "15 por ciento", d("15")));

        assertThat(quote.finalTotal()).isEqualByComparingTo("51000.00");
        assertThat(quote.source()).isEqualTo(PriceSource.PROMOTION);
    }

    @Test
    void aPromotionThatDoesNotImproveTheListPrice_isNotApplied() {
        PriceQuote quote = quote(WINE, 1, PromotionRule.fixedPrice(7L, "mismo precio", d("10000")));

        assertThat(quote.source()).isEqualTo(PriceSource.RETAIL);
        assertThat(quote.promotion()).isNull();
        assertThat(quote.hasDiscount()).isFalse();
    }

    @Test
    void tie_betweenPromotions_picksTheOldestIdRegardlessOfTheOrderTheyAreGiven() {
        PromotionRule newer = PromotionRule.percentOff(9L, "mitad nueva", d("50"));
        PromotionRule older = PromotionRule.buyXPayY(4L, "2x1 antigua", 2, 1);   // 2 unidades: 10.000 = 50 %

        assertThat(quote(WINE, 2, newer, older).promotion().id()).isEqualTo(4L);
        assertThat(quote(WINE, 2, older, newer).promotion().id()).isEqualTo(4L);
    }

    @Test
    void theResultDoesNotDependOnTheOrderOfThePromotions() {
        List<PromotionRule> rules = new ArrayList<>(List.of(
                PromotionRule.percentOff(1L, "a", d("10")),
                PromotionRule.percentOff(2L, "b", d("25")),
                PromotionRule.amountOff(3L, "c", d("2500")),
                PromotionRule.buyXPayY(4L, "d", 3, 2),
                PromotionRule.fixedPrice(5L, "e", d("7500"))));

        PriceQuote reference = PricingEngine.quote(WINE_WITH_WHOLESALE, 7, rules);
        Random random = new Random(42);

        for (int i = 0; i < 50; i++) {
            Collections.shuffle(rules, random);
            PriceQuote shuffled = PricingEngine.quote(WINE_WITH_WHOLESALE, 7, rules);

            assertThat(shuffled.finalTotal()).isEqualByComparingTo(reference.finalTotal());
            assertThat(shuffled.promotion()).isEqualTo(reference.promotion());
            assertThat(shuffled.source()).isEqualTo(reference.source());
        }
    }

    // ------------------------------------------------------------------ garantias

    @Test
    void theCustomerNeverPaysMoreThanTheListPrice_andAmountsAlwaysAddUp() {
        List<PromotionRule> rules = List.of(
                PromotionRule.percentOff(1L, "p", d("12.5")),
                PromotionRule.amountOff(2L, "a", d("333.33")),
                PromotionRule.fixedPrice(3L, "f", d("9999.99")),
                PromotionRule.fixedPrice(4L, "f2", d("20000")),
                PromotionRule.buyXPayY(5L, "x", 4, 3));

        for (int quantity = 1; quantity <= 40; quantity++) {
            PriceQuote quote = PricingEngine.quote(WINE_WITH_WHOLESALE, quantity, rules);

            assertThat(quote.finalTotal()).isLessThanOrEqualTo(quote.originalTotal());
            assertThat(quote.discountAmount().signum()).isGreaterThanOrEqualTo(0);
            assertThat(quote.originalTotal().subtract(quote.discountAmount())).isEqualByComparingTo(quote.finalTotal());
            assertThat(quote.finalTotal().scale()).isEqualTo(2);
        }
    }

    @Test
    void roundingIsHalfUpOnTheLineTotal_notPerUnit() {
        PriceLine line = new PriceLine(d("33.33"), null, null);

        PriceQuote quote = quote(line, 7, PromotionRule.percentOff(1L, "15", d("15")));

        // 7 x 33,33 = 233,31; x 0,85 = 198,3135 -> 198,31 (por unidad: 28,3305 -> 28,33 x 7 = 198,31 igual; el
        // redondeo se hace una sola vez sobre el total de la linea)
        assertThat(quote.originalTotal()).isEqualByComparingTo("233.31");
        assertThat(quote.finalTotal()).isEqualByComparingTo("198.31");
    }

    @Test
    void zeroPricedVariant_isHandled() {
        PriceQuote quote = quote(new PriceLine(BigDecimal.ZERO, null, null), 2, PromotionRule.buyXPayY(1L, "2x1", 2, 1));

        assertThat(quote.finalTotal()).isEqualByComparingTo("0.00");
        assertThat(quote.effectiveUnitPrice()).isEqualByComparingTo("0.00");
    }

    // ------------------------------------------------------------------ entradas invalidas

    @Test
    void rejectsQuantitiesBelowOne() {
        assertThatThrownBy(() -> quote(WINE, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> quote(WINE, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAMissingRetailPrice() {
        assertThatThrownBy(() -> new PriceLine(null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PriceLine(d("-1"), null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PricingEngine.quote(null, 1, List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ignoresNullEntriesInThePromotionList() {
        List<PromotionRule> withNull = new ArrayList<>();
        withNull.add(null);
        withNull.add(PromotionRule.percentOff(1L, "10", d("10")));

        assertThat(PricingEngine.quote(WINE, 1, withNull).finalTotal()).isEqualByComparingTo("9000.00");
    }
}
