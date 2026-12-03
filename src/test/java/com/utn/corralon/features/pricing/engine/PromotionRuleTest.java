package com.utn.corralon.features.pricing.engine;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromotionRuleTest {

    @Test
    void percentOff_mustBeAboveZeroAndAtMost100() {
        assertThatThrownBy(() -> PromotionRule.percentOff(1L, "x", BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromotionRule.percentOff(1L, "x", new BigDecimal("-5"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromotionRule.percentOff(1L, "x", new BigDecimal("100.01"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromotionRule.percentOff(1L, "x", null)).isInstanceOf(IllegalArgumentException.class);

        assertThat(PromotionRule.percentOff(1L, "x", new BigDecimal("100")).value()).isEqualByComparingTo("100");
    }

    @Test
    void amountOff_andFixedPrice_mustBePositive() {
        assertThatThrownBy(() -> PromotionRule.amountOff(1L, "x", BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromotionRule.fixedPrice(1L, "x", BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromotionRule.fixedPrice(1L, "x", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void buyXPayY_paysAtLeastOneAndLessThanWhatIsTaken() {
        assertThatThrownBy(() -> PromotionRule.buyXPayY(1L, "x", 2, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromotionRule.buyXPayY(1L, "x", 2, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PromotionRule.buyXPayY(1L, "x", 1, 1)).isInstanceOf(IllegalArgumentException.class);

        assertThat(PromotionRule.buyXPayY(1L, "x", 4, 3).detail()).isEqualTo("4x3");
    }

    @Test
    void aTypeIsRequired() {
        assertThatThrownBy(() -> new PromotionRule(1L, "x", null, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detailIsAShortReadableText() {
        assertThat(PromotionRule.percentOff(1L, "x", new BigDecimal("20.00")).detail()).isEqualTo("20 %");
        assertThat(PromotionRule.percentOff(1L, "x", new BigDecimal("12.5")).detail()).isEqualTo("12.5 %");
        assertThat(PromotionRule.buyXPayY(1L, "x", 2, 1).detail()).isEqualTo("2x1");
        assertThat(PromotionRule.buyXPayY(1L, "x", 3, 2).detail()).isEqualTo("3x2");
        assertThat(PromotionRule.fixedPrice(1L, "x", BigDecimal.TEN).detail()).isEqualTo("Precio promocional");
        assertThat(PromotionRule.amountOff(1L, "x", new BigDecimal("500.00")).detail()).contains("500").contains("por unidad");
    }
}
