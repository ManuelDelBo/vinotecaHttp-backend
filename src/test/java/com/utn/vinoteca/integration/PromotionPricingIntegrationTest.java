package com.utn.vinoteca.integration;

import com.utn.vinoteca.features.pricing.engine.PriceQuote;
import com.utn.vinoteca.features.pricing.engine.PriceSource;
import com.utn.vinoteca.features.pricing.engine.PromotionRule;
import com.utn.vinoteca.features.pricing.service.PricingService;
import com.utn.vinoteca.features.pricing.service.PromotionSource;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.promotion.entity.PromotionEntity;
import com.utn.vinoteca.features.promotion.repository.PromotionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 3: las promociones guardadas en MySQL alimentan al motor de precios real (PricingService con la fuente de la
 * base y el reloj de Argentina): vigencia, campanas, mejor alternativa, desempates y variantes inactivas.
 */
class PromotionPricingIntegrationTest extends AbstractPromotionIntegrationTest {

    @Autowired
    private PricingService pricingService;

    @Autowired
    private PromotionSource promotionSource;

    @Autowired
    private PromotionRepository promotionRepository;

    private PriceQuote quote(ProductVariantEntity variant, int quantity) {
        return transaction().execute(status ->
                pricingService.quote(productVariantRepository.findById(variant.getId()).orElseThrow(), quantity));
    }

    private Map<UUID, List<PromotionRule>> rulesAt(ProductVariantEntity variant, LocalDateTime at) {
        return transaction().execute(status ->
                promotionSource.promotionsFor(List.of(productVariantRepository.findById(variant.getId()).orElseThrow()), at));
    }

    /** Crea y activa una promocion independiente vigente ahora. */
    private String livePromotion(String admin, String name, String type, String value, Integer buy, Integer pay,
                                 String variants) throws Exception {
        String id = createPromotion(admin, promotionJson(name, type, value, buy, pay, now().minusHours(1), now().plusDays(2), null, variants));
        activatePromotion(admin, id);
        return id;
    }

    // ------------------------------------------------------------------ tipos aplicados

    @Test
    void percentOff_appliesToRetail() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        livePromotion(admin, "20%", "PERCENT_OFF", "20", null, null, variantsJson(variant));

        PriceQuote quote = quote(variant, 1);

        assertThat(quote.source()).isEqualTo(PriceSource.PROMOTION);
        assertThat(quote.finalTotal()).isEqualByComparingTo("800.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("200.00");
        assertThat(quote.promotion().name()).isEqualTo("20%");
    }

    @Test
    void amountOff_isPerUnit() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        livePromotion(admin, "300 menos", "AMOUNT_OFF", "300", null, null, variantsJson(variant));

        PriceQuote quote = quote(variant, 4);

        assertThat(quote.finalTotal()).isEqualByComparingTo("2800.00");
        assertThat(quote.discountAmount()).isEqualByComparingTo("1200.00");
    }

    @Test
    void fixedPrice_isPerVariant() throws Exception {
        String admin = adminToken();
        ProductVariantEntity cheap = wine("1000.00");
        ProductVariantEntity dear = wine("5000.00");
        livePromotion(admin, "Fijo", "FIXED_PRICE", null, null, null,
                "[" + variantJson(cheap, "900.00") + "," + variantJson(dear, "3500.00") + "]");

        assertThat(quote(cheap, 2).finalTotal()).isEqualByComparingTo("1800.00");
        assertThat(quote(dear, 2).finalTotal()).isEqualByComparingTo("7000.00");
    }

    @Test
    void twoForOne_threeUnitsAt10000_pays20000() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("10000.00");
        livePromotion(admin, "2x1", "BUY_X_PAY_Y", null, 2, 1, variantsJson(variant));

        PriceQuote three = quote(variant, 3);
        assertThat(three.originalTotal()).isEqualByComparingTo("30000.00");
        assertThat(three.finalTotal()).isEqualByComparingTo("20000.00");
        assertThat(three.discountAmount()).isEqualByComparingTo("10000.00");

        assertThat(quote(variant, 4).finalTotal()).isEqualByComparingTo("20000.00");

        // Con una sola unidad no hay descuento: no se informa ninguna promocion
        PriceQuote one = quote(variant, 1);
        assertThat(one.source()).isEqualTo(PriceSource.RETAIL);
        assertThat(one.promotion()).isNull();
    }

    @Test
    void threeForTwo_countsOnlyUnitsOfTheSameVariant() throws Exception {
        String admin = adminToken();
        ProductVariantEntity red = wine("1000.00");
        ProductVariantEntity white = addVariant(red, "1 L", "1000.00", 100, true);
        livePromotion(admin, "3x2", "BUY_X_PAY_Y", null, 3, 2, variantsJson(red, white));

        // 3 de la misma variante: paga 2
        assertThat(quote(red, 3).finalTotal()).isEqualByComparingTo("2000.00");
        // 2 + 1 de variantes distintas, aunque sean del mismo producto: cada linea se cotiza por separado (sin descuento)
        assertThat(quote(red, 2).finalTotal()).isEqualByComparingTo("2000.00");
        assertThat(quote(white, 1).finalTotal()).isEqualByComparingTo("1000.00");
        // 7 = 2 grupos de 3 (paga 4) + 1
        assertThat(quote(red, 7).finalTotal()).isEqualByComparingTo("5000.00");
    }

    // ------------------------------------------------------------------ mejor alternativa

    @Test
    void picksTheLowestAmongRetailWholesaleAndPromotions_withoutStacking() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(variant.getId()).orElseThrow();
            managed.setWholesalePrice(new BigDecimal("700.00"));
            managed.setWholesaleMinQty(10);
            productVariantRepository.save(managed);
        });
        livePromotion(admin, "10%", "PERCENT_OFF", "10", null, null, variantsJson(variant));
        livePromotion(admin, "25%", "PERCENT_OFF", "25", null, null, variantsJson(variant));

        // 1 unidad: gana la promocion del 25% (750), sin sumarle la del 10%
        PriceQuote single = quote(variant, 1);
        assertThat(single.finalTotal()).isEqualByComparingTo("750.00");
        assertThat(single.promotion().name()).isEqualTo("25%");

        // 10 unidades: el mayorista (7000) es mejor que el 25% (7500)
        PriceQuote wholesale = quote(variant, 10);
        assertThat(wholesale.source()).isEqualTo(PriceSource.WHOLESALE);
        assertThat(wholesale.finalTotal()).isEqualByComparingTo("7000.00");
    }

    @Test
    void tie_promotionBeatsWholesale_andBetweenPromotionsTheLowestIdWins() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(variant.getId()).orElseThrow();
            managed.setWholesalePrice(new BigDecimal("800.00"));
            managed.setWholesaleMinQty(1);
            productVariantRepository.save(managed);
        });
        String older = livePromotion(admin, "Primera", "PERCENT_OFF", "20", null, null, variantsJson(variant));
        livePromotion(admin, "Segunda", "AMOUNT_OFF", "200", null, null, variantsJson(variant));

        // Las tres opciones cuestan 800: gana una promocion (no el mayorista) y entre ellas la de menor ID
        PriceQuote quote = quote(variant, 1);

        assertThat(quote.finalTotal()).isEqualByComparingTo("800.00");
        assertThat(quote.source()).isEqualTo(PriceSource.PROMOTION);
        assertThat(quote.promotion().name()).isEqualTo("Primera");
        assertThat(promotionRepository.findByExternalId(UUID.fromString(older)).orElseThrow().getId())
                .isEqualTo(quote.promotion().id());
    }

    // ------------------------------------------------------------------ vigencia

    @Test
    void validity_startIsInclusiveAndEndIsExclusive_atTheExactInstant() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        LocalDateTime start = now().plusDays(1);
        LocalDateTime end = now().plusDays(2);
        activatePromotion(admin, createPromotion(admin, promotionJson("Ventana", "PERCENT_OFF", "10", null, null, start, end, null, variantsJson(variant))));

        assertThat(rulesAt(variant, start.minusNanos(1000))).isEmpty();
        assertThat(rulesAt(variant, start)).hasSize(1);
        assertThat(rulesAt(variant, end.minusNanos(1000))).hasSize(1);
        assertThat(rulesAt(variant, end)).isEmpty();
        assertThat(rulesAt(variant, end.plusDays(1))).isEmpty();
    }

    @Test
    void aFuturePromotion_doesNotAffectThePricesYet() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        activatePromotion(admin, createPromotion(admin, promotionJson("Futura", "PERCENT_OFF", "50", null, null,
                now().plusDays(1), now().plusDays(2), null, variantsJson(variant))));

        assertThat(quote(variant, 1).source()).isEqualTo(PriceSource.RETAIL);
    }

    @Test
    void anExpiredPromotion_stopsApplyingWithoutAnyJob() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String id = livePromotion(admin, "Por vencer", "PERCENT_OFF", "50", null, null, variantsJson(variant));
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("500.00");

        // Pasa el tiempo: el fin queda en el pasado. Sigue "activa" en la base, pero ya no se aplica.
        transaction().executeWithoutResult(status -> {
            PromotionEntity promotion = promotionRepository.findByExternalId(UUID.fromString(id)).orElseThrow();
            promotion.setStartAt(now().minusDays(2));
            promotion.setEndAt(now().minusSeconds(1));
            promotionRepository.save(promotion);
        });

        assertThat(quote(variant, 1).source()).isEqualTo(PriceSource.RETAIL);
    }

    @Test
    void deactivating_stopsApplyingImmediately() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String id = livePromotion(admin, "Apagable", "PERCENT_OFF", "50", null, null, variantsJson(variant));
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("500.00");

        postEmpty(admin, "/api/promotions/" + id + "/deactivate").andExpect(status().isOk());

        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("1000.00");
    }

    // ------------------------------------------------------------------ campanas

    @Test
    void aCampaignPromotion_appliesOnlyWhileTheCampaignIsPublishedAndCurrent() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String campaign = createCampaign(admin, "Camp " + shortId(), now().minusDays(1), now().plusDays(5));
        activatePromotion(admin, createPromotion(admin, promotionJson("En campana", "PERCENT_OFF", "30", null, null,
                now().minusHours(1), now().plusDays(2), campaign, variantsJson(variant))));

        // La promocion esta activa pero la campana no esta publicada: no se aplica
        assertThat(quote(variant, 1).source()).isEqualTo(PriceSource.RETAIL);

        activateCampaign(admin, campaign);
        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("700.00");

        postEmpty(admin, "/api/campaigns/" + campaign + "/deactivate").andExpect(status().isOk());
        assertThat(quote(variant, 1).source()).isEqualTo(PriceSource.RETAIL);
    }

    @Test
    void anIndependentPromotion_doesNotNeedAnyCampaign() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        livePromotion(admin, "Suelta", "PERCENT_OFF", "10", null, null, variantsJson(variant));

        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("900.00");
    }

    // ------------------------------------------------------------------ participantes

    @Test
    void inactiveVariantsAndProductsDoNotParticipate_andLaterVariantsAreNotIncluded() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        ProductVariantEntity sibling = addVariant(variant, "1 L", "2000.00", 10, true);
        livePromotion(admin, "Dos variantes", "PERCENT_OFF", "50", null, null, variantsJson(variant, sibling));
        ProductVariantEntity later = addVariant(variant, "Magnum", "4000.00", 10, true);

        assertThat(quote(variant, 1).finalTotal()).isEqualByComparingTo("500.00");
        assertThat(quote(sibling, 1).finalTotal()).isEqualByComparingTo("1000.00");
        // La variante creada despues no recibe la promocion
        assertThat(quote(later, 1).source()).isEqualTo(PriceSource.RETAIL);

        setVariantActive(sibling, false);
        assertThat(rulesAt(sibling, now())).isEmpty();

        setProductActive(variant, false);
        assertThat(rulesAt(variant, now())).isEmpty();
    }

    // ------------------------------------------------------------------ consistencia carrito / checkout

    @Test
    void cartAndCheckout_useTheSameStoredPromotion_andChangingItInvalidatesTheExpectedTotal() throws Exception {
        String admin = adminToken();
        String customer = registerCustomer();
        ProductVariantEntity variant = wine("10000.00");
        String id = livePromotion(admin, "2x1", "BUY_X_PAY_Y", null, 2, 1, variantsJson(variant));

        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\":\"" + variant.getExternalId() + "\",\"quantity\":3}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(jsonPath("$.totalAmount").value(20000.00))
                .andExpect(jsonPath("$.cartItems[0].promotionName").value("2x1"));

        // El administrador apaga la promocion mientras el cliente miraba el carrito: el total esperado ya no es el real
        postEmpty(admin, "/api/promotions/" + id + "/deactivate").andExpect(status().isOk());

        mockMvc.perform(post("/api/carts/checkout").header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP").param("expectedTotal", "20000.00"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHECKOUT_PRICE_CHANGED"))
                .andExpect(jsonPath("$.currentTotal").value(30000.00));
    }

    @Test
    void concurrentQuotesWhileThePromotionIsToggled_alwaysSeeOneConsistentPrice() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String id = livePromotion(admin, "Parpadeante", "PERCENT_OFF", "50", null, null, variantsJson(variant));

        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            List<java.util.concurrent.Future<java.util.Set<String>>> readers = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) {
                readers.add(pool.submit(() -> {
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (int n = 0; n < 40; n++) {
                        seen.add(quote(variant, 1).finalTotal().toPlainString());
                    }
                    return seen;
                }));
            }
            var toggler = pool.submit(() -> {
                for (int n = 0; n < 10; n++) {
                    postEmpty(admin, "/api/promotions/" + id + (n % 2 == 0 ? "/deactivate" : "/activate"));
                }
                return null;
            });

            toggler.get();
            for (var reader : readers) {
                // Solo existen dos precios posibles: nunca un valor intermedio
                assertThat(reader.get()).isSubsetOf("1000.00", "500.00");
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
