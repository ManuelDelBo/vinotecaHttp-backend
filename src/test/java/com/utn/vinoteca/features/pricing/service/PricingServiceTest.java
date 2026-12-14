package com.utn.vinoteca.features.pricing.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.pricing.engine.PriceQuote;
import com.utn.vinoteca.features.pricing.engine.PriceSource;
import com.utn.vinoteca.features.pricing.engine.PromotionRule;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricingServiceTest {

    /** 2026-12-01 13:00 UTC = 10:00 en Argentina (UTC-3). */
    private static final Instant NOW = Instant.parse("2026-12-01T13:00:00Z");

    @Mock
    private PromotionSource promotionSource;

    private PricingService pricingService;

    private ProductVariantEntity variant;

    @BeforeEach
    void setUp() {
        pricingService = new PricingService(promotionSource, Clock.fixed(NOW, AppTime.ARGENTINA));

        variant = ProductVariantEntity.builder()
                .externalId(UUID.randomUUID())
                .attribute("750ml")
                .price(new BigDecimal("100.00"))
                .wholesalePrice(new BigDecimal("80.00"))
                .wholesaleMinQty(10)
                .stock(100)
                .active(true)
                .build();
    }

    private void promotionsAre(ProductVariantEntity forVariant, PromotionRule... rules) {
        when(promotionSource.promotionsFor(any(), any())).thenReturn(Map.of(forVariant.getExternalId(), List.of(rules)));
    }

    @Test
    void calculateUnitPrice_shouldUseActivePromotionEvenWhenQuantityReachesWholesaleMinimum() {
        // Antes: "la oferta vigente gana al mayorista". Ahora gana el menor importe: promocion 70 < mayorista 80.
        promotionsAre(variant, PromotionRule.fixedPrice(1L, "Oferta", new BigDecimal("70.00")));

        BigDecimal unitPrice = pricingService.calculateUnitPrice(variant, 20);

        assertThat(unitPrice).isEqualByComparingTo("70.00");
    }

    @Test
    void calculateUnitPrice_shouldUseRetailPriceWhenQuantityIsBelowWholesaleMinimum() {
        when(promotionSource.promotionsFor(any(), any())).thenReturn(Map.of());

        BigDecimal unitPrice = pricingService.calculateUnitPrice(variant, 9);

        assertThat(unitPrice).isEqualByComparingTo("100.00");
    }

    @Test
    void calculateUnitPrice_shouldUseWholesalePriceWhenQuantityReachesWholesaleMinimum() {
        when(promotionSource.promotionsFor(any(), any())).thenReturn(Map.of());

        BigDecimal unitPrice = pricingService.calculateUnitPrice(variant, 10);

        assertThat(unitPrice).isEqualByComparingTo("80.00");
    }

    @Test
    void calculateUnitPrice_shouldUseRetailPriceWhenVariantHasNoWholesaleConfiguration() {
        ProductVariantEntity variantWithoutWholesale = ProductVariantEntity.builder()
                .externalId(UUID.randomUUID())
                .attribute("500ml")
                .price(new BigDecimal("50.00"))
                .stock(100)
                .active(true)
                .build();

        when(promotionSource.promotionsFor(any(), any())).thenReturn(Map.of());

        BigDecimal unitPrice = pricingService.calculateUnitPrice(variantWithoutWholesale, 100);

        assertThat(unitPrice).isEqualByComparingTo("50.00");
    }

    @Test
    void calculateUnitPrice_withoutQuantity_isTheRetailPriceAndDoesNotQueryPromotions() {
        assertThat(pricingService.calculateUnitPrice(variant, null)).isEqualByComparingTo("100.00");

        verify(promotionSource, never()).promotionsFor(any(), any());
    }

    @Test
    void calculateUnitPrice_isTheEffectiveUnitPriceWhenThePromotionIsByQuantity() {
        promotionsAre(variant, PromotionRule.buyXPayY(1L, "2x1", 2, 1));

        // 3 unidades: paga 2 de 100 = 200 -> 66,67 efectivo
        assertThat(pricingService.calculateUnitPrice(variant, 3)).isEqualByComparingTo("66.67");
    }

    @Test
    void quote_returnsTheLineBreakdown() {
        promotionsAre(variant, PromotionRule.buyXPayY(5L, "Fin de semana", 2, 1));

        PriceQuote quote = pricingService.quote(variant, 3);

        assertThat(quote.quantity()).isEqualTo(3);
        assertThat(quote.originalTotal()).isEqualByComparingTo("300.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("100.00");
        assertThat(quote.finalTotal()).isEqualByComparingTo("200.00");
        assertThat(quote.source()).isEqualTo(PriceSource.PROMOTION);
        assertThat(quote.promotion().name()).isEqualTo("Fin de semana");
    }

    @Test
    @SuppressWarnings("unchecked")
    void quoteAll_readsThePromotionsOnceForTheWholeCartAndKeepsTheOrder() {
        ProductVariantEntity other = ProductVariantEntity.builder()
                .externalId(UUID.randomUUID()).attribute("1,5 L").price(new BigDecimal("250.00")).stock(5).active(true).build();

        when(promotionSource.promotionsFor(any(), any())).thenReturn(
                Map.of(other.getExternalId(), List.of(PromotionRule.percentOff(1L, "10", new BigDecimal("10")))));

        List<PriceQuote> quotes = pricingService.quoteAll(List.of(
                new PricingService.QuoteRequest(variant, 2),
                new PricingService.QuoteRequest(other, 2),
                new PricingService.QuoteRequest(variant, 12)));

        verify(promotionSource).promotionsFor(any(Collection.class), any(LocalDateTime.class));
        assertThat(quotes).hasSize(3);
        assertThat(quotes.get(0).finalTotal()).isEqualByComparingTo("200.00");   // minorista
        assertThat(quotes.get(1).finalTotal()).isEqualByComparingTo("450.00");   // 10 % de 500
        assertThat(quotes.get(2).finalTotal()).isEqualByComparingTo("960.00");   // mayorista 12 x 80
        assertThat(quotes.get(2).source()).isEqualTo(PriceSource.WHOLESALE);
    }

    @Test
    void quoteAll_withNoLines_doesNothing() {
        assertThat(pricingService.quoteAll(List.of())).isEmpty();
        assertThat(pricingService.quoteAll(null)).isEmpty();

        verify(promotionSource, never()).promotionsFor(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void promotionsAreResolvedAtTheArgentinaWallClock_notUtcNorTheJvmZone() {
        when(promotionSource.promotionsFor(any(), any())).thenReturn(Map.of());

        pricingService.quote(variant, 1);

        ArgumentCaptor<LocalDateTime> now = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(promotionSource).promotionsFor(any(Collection.class), now.capture());
        // 13:00 UTC = 10:00 en Buenos Aires.
        assertThat(now.getValue()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 0));
    }

    @Test
    void emptyPromotionSource_meansRetailOrWholesalePricesOnly() {
        PricingService withoutPromotions = new PricingService((variants, now) -> java.util.Map.of(), Clock.fixed(NOW, AppTime.ARGENTINA));

        assertThat(withoutPromotions.calculateUnitPrice(variant, 1)).isEqualByComparingTo("100.00");
        assertThat(withoutPromotions.calculateUnitPrice(variant, 10)).isEqualByComparingTo("80.00");
    }
}
