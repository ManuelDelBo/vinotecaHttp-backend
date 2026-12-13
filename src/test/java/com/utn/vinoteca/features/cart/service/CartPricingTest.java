package com.utn.vinoteca.features.cart.service;

import com.utn.vinoteca.features.cart.dto.CartResponseDTO;
import com.utn.vinoteca.features.cart_item.dto.CartItemResponseDTO;
import com.utn.vinoteca.features.pricing.engine.PriceLine;
import com.utn.vinoteca.features.pricing.engine.PriceQuote;
import com.utn.vinoteca.features.pricing.engine.PriceSource;
import com.utn.vinoteca.features.pricing.engine.PricingEngine;
import com.utn.vinoteca.features.pricing.engine.PromotionRule;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CartPricingTest {

    private static final PriceLine WINE = new PriceLine(new BigDecimal("10000.00"), null, null);

    private static CartItemResponseDTO line(PriceQuote quote, boolean available) {
        CartItemResponseDTO item = new CartItemResponseDTO();
        CartPricing.applyQuote(item, quote);
        item.setAvailable(available);
        return item;
    }

    @Test
    void applyQuote_copiesTheWholeBreakdown_andTheLineTotalIsTheFinalAmount() {
        PriceQuote quote = PricingEngine.quote(WINE, 3, List.of(PromotionRule.buyXPayY(5L, "Fin de semana", 2, 1)));
        CartItemResponseDTO item = line(quote, true);

        assertThat(item.getOriginalUnitPrice()).isEqualByComparingTo("10000.00");
        assertThat(item.getOriginalTotal()).isEqualByComparingTo("30000.00");
        assertThat(item.getDiscountAmount()).isEqualByComparingTo("10000.00");
        assertThat(item.getLineTotal()).isEqualByComparingTo("20000.00");
        assertThat(item.getPriceSource()).isEqualTo(PriceSource.PROMOTION);
        assertThat(item.getPromotionName()).isEqualTo("Fin de semana");
        assertThat(item.getPromotionDetail()).isEqualTo("2x1");
        // unitPrice es el efectivo y referencial; lo que se cobra es lineTotal.
        assertThat(item.getUnitPrice()).isEqualByComparingTo("6666.67");
    }

    @Test
    void applyQuote_retailHasNoPromotionData() {
        CartItemResponseDTO item = line(PricingEngine.quote(WINE, 2, List.of()), true);

        assertThat(item.getPriceSource()).isEqualTo(PriceSource.RETAIL);
        assertThat(item.getPromotionName()).isNull();
        assertThat(item.getPromotionDetail()).isNull();
        assertThat(item.getDiscountAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void totals_onlyCountAvailableLines_andListMinusDiscountsEqualsTheTotal() {
        CartItemResponseDTO promotion = line(PricingEngine.quote(WINE, 3,
                List.of(PromotionRule.buyXPayY(5L, "2x1", 2, 1))), true);
        CartItemResponseDTO retail = line(PricingEngine.quote(WINE, 1, List.of()), true);
        CartItemResponseDTO unavailable = line(PricingEngine.quote(WINE, 4, List.of()), false);

        CartResponseDTO cart = new CartResponseDTO();
        CartPricing.applyTotals(cart, List.of(promotion, retail, unavailable));

        assertThat(cart.getTotalAmount()).isEqualByComparingTo("30000.00");
        assertThat(cart.getItemsOriginalTotal()).isEqualByComparingTo("40000.00");
        assertThat(cart.getPromotionsDiscountTotal()).isEqualByComparingTo("10000.00");
        assertThat(cart.getItemsOriginalTotal().subtract(cart.getPromotionsDiscountTotal()))
                .isEqualByComparingTo(cart.getTotalAmount());
    }

    @Test
    void totals_ofAnEmptyCartAreZero() {
        CartResponseDTO cart = new CartResponseDTO();
        CartPricing.applyTotals(cart, List.of());

        assertThat(cart.getTotalAmount()).isEqualByComparingTo("0.00");
        assertThat(cart.getItemsOriginalTotal()).isEqualByComparingTo("0.00");
        assertThat(cart.getPromotionsDiscountTotal()).isEqualByComparingTo("0.00");
    }

    @Test
    void finalTotal_sumsTheQuotesWithTwoDecimals() {
        List<PriceQuote> quotes = List.of(
                PricingEngine.quote(WINE, 3, List.of(PromotionRule.buyXPayY(5L, "2x1", 2, 1))),
                PricingEngine.quote(new PriceLine(new BigDecimal("33.33"), null, null), 7,
                        List.of(PromotionRule.percentOff(6L, "15", new BigDecimal("15")))));

        assertThat(CartPricing.finalTotal(quotes)).isEqualByComparingTo("20198.31");
        assertThat(CartPricing.finalTotal(List.of())).isEqualByComparingTo("0.00");
    }
}
