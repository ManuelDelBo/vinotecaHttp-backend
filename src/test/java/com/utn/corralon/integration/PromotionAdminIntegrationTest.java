package com.utn.corralon.integration;

import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Etapa 3: administracion de promociones (tipos, reglas, variantes y permisos) contra MySQL real. */
class PromotionAdminIntegrationTest extends AbstractPromotionIntegrationTest {

    private final LocalDateTime start = now().minusHours(1);
    private final LocalDateTime end = now().plusDays(3);

    // ------------------------------------------------------------------ tipos

    @Test
    void create_percentOff_independent_startsInactiveWithItsVariants() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");

        postJson(admin, "/api/promotions", promotionJson("20 por ciento", "PERCENT_OFF", "20", null, null, start, end, null,
                variantsJson(variant)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("PERCENT_OFF"))
                .andExpect(jsonPath("$.detail").value("20 %"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.campaignId").doesNotExist())
                .andExpect(jsonPath("$.variants", hasSize(1)))
                .andExpect(jsonPath("$.variants[0].variantId").value(variant.getExternalId().toString()))
                .andExpect(jsonPath("$.variants[0].participating").value(true));
    }

    @Test
    void create_eachTypeWithItsOwnFields() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");

        postJson(admin, "/api/promotions", promotionJson("Monto", "AMOUNT_OFF", "150.50", null, null, start, end, null, null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.detail").value("$ 150.5 menos por unidad"));
        postJson(admin, "/api/promotions", promotionJson("2x1", "BUY_X_PAY_Y", null, 2, 1, start, end, null, null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.detail").value("2x1"));
        postJson(admin, "/api/promotions", promotionJson("3x2", "BUY_X_PAY_Y", null, 3, 2, start, end, null, null))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.detail").value("3x2"));
        postJson(admin, "/api/promotions", promotionJson("Fijo", "FIXED_PRICE", null, null, null, start, end, null,
                "[" + variantJson(variant, "800.00") + "]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.variants[0].fixedPrice").value(800.00));
    }

    @Test
    void create_rejectsFieldsThatDoNotBelongToTheTypeOrAreOutOfRange() throws Exception {
        String admin = adminToken();

        postJson(admin, "/api/promotions", promotionJson("Cero", "PERCENT_OFF", "0", null, null, start, end, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Cien uno", "PERCENT_OFF", "100.01", null, null, start, end, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Sin valor", "PERCENT_OFF", null, null, null, start, end, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Monto negativo", "AMOUNT_OFF", "-1", null, null, start, end, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("2x2", "BUY_X_PAY_Y", null, 2, 2, start, end, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Porcentaje con cantidades", "PERCENT_OFF", "10", 2, 1, start, end, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Fijo con valor", "FIXED_PRICE", "10", null, null, start, end, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", "{\"name\":\"Tipo raro\",\"type\":\"COUPON\",\"startAt\":\"" + start + "\",\"endAt\":\"" + end + "\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void create_validatesDates() throws Exception {
        String admin = adminToken();

        postJson(admin, "/api/promotions", promotionJson("Invertida", "PERCENT_OFF", "10", null, null, end, start, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Igual", "PERCENT_OFF", "10", null, null, start, start, null, null))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Ya termino", "PERCENT_OFF", "10", null, null,
                now().minusDays(5), now().minusDays(1), null, null))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ variantes

    @Test
    void variants_onlyActiveVariantsOfActiveProductsCanBeAdded() throws Exception {
        String admin = adminToken();
        ProductVariantEntity active = wine("500.00");
        ProductVariantEntity inactiveVariant = addVariant(active, "1 L", "900.00", 10, false);
        ProductVariantEntity otherProduct = wine("700.00");
        setProductActive(otherProduct, false);

        String promotion = createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, end, null, null));

        postJson(admin, "/api/promotions/" + promotion + "/variants", "{\"variants\":" + variantsJson(inactiveVariant) + "}")
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no está activa")));
        postJson(admin, "/api/promotions/" + promotion + "/variants", "{\"variants\":" + variantsJson(otherProduct) + "}")
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions/" + promotion + "/variants", "{\"variants\":" + variantsJson(active) + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variants", hasSize(1)));
        postJson(admin, "/api/promotions/" + promotion + "/variants", "{\"variants\":[]}")
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions/" + promotion + "/variants",
                "{\"variants\":[{\"variantId\":\"" + java.util.UUID.randomUUID() + "\"}]}")
                .andExpect(status().isNotFound());
    }

    @Test
    void addAllVariantsOfAProduct_isManual_skipsInactiveOnes_andLaterVariantsAreNotAddedAutomatically() throws Exception {
        String admin = adminToken();
        ProductVariantEntity first = wine("500.00");
        ProductVariantEntity second = addVariant(first, "1 L", "900.00", 10, true);
        addVariant(first, "Magnum", "1500.00", 10, false);
        String productId = productOf(first).getExternalId().toString();

        String promotion = createPromotion(admin, promotionJson("Todo el producto", "PERCENT_OFF", "10", null, null, start, end, null, null));

        postJson(admin, "/api/promotions/" + promotion + "/variants/products/" + productId, "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variants", hasSize(2)));

        // Repetir la accion no duplica
        postJson(admin, "/api/promotions/" + promotion + "/variants/products/" + productId, "{}")
                .andExpect(jsonPath("$.variants", hasSize(2)));

        // Una variante creada despues NO se agrega sola
        addVariant(first, "Doble magnum", "3000.00", 10, true);
        mockMvc.perform(get("/api/promotions/" + promotion).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.variants", hasSize(2)))
                .andExpect(jsonPath("$.variants[?(@.variantId=='" + second.getExternalId() + "')]").exists());
    }

    @Test
    void addAllVariantsOfAProduct_withFixedPrice_needsOnePriceForThemAll() throws Exception {
        String admin = adminToken();
        ProductVariantEntity first = wine("500.00");
        addVariant(first, "1 L", "900.00", 10, true);
        String productId = productOf(first).getExternalId().toString();
        String promotion = createPromotion(admin, promotionJson("Fijo todo", "FIXED_PRICE", null, null, null, start, end, null, null));

        postJson(admin, "/api/promotions/" + promotion + "/variants/products/" + productId, "{}")
                .andExpect(status().isBadRequest());
        // 450 es menor que 500 y que 900
        postJson(admin, "/api/promotions/" + promotion + "/variants/products/" + productId, "{\"fixedPrice\":450.00}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variants", hasSize(2)));
    }

    @Test
    void removeVariant_worksOnDraft_butAnActivePromotionKeepsAtLeastOne() throws Exception {
        String admin = adminToken();
        ProductVariantEntity first = wine("500.00");
        ProductVariantEntity second = addVariant(first, "1 L", "900.00", 10, true);
        String promotion = createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, end, null, variantsJson(first, second)));
        activatePromotion(admin, promotion);

        mockMvc.perform(delete("/api/promotions/{id}/variants/{v}", promotion, first.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.variants", hasSize(1)));
        mockMvc.perform(delete("/api/promotions/{id}/variants/{v}", promotion, second.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isConflict());
        mockMvc.perform(delete("/api/promotions/{id}/variants/{v}", promotion, first.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------ descuento real

    @Test
    void fixedPriceAtOrAboveTheRetailPrice_andAmountOffAtOrAboveThePrice_areRejected() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("500.00");

        postJson(admin, "/api/promotions", promotionJson("Fijo igual", "FIXED_PRICE", null, null, null, start, end, null,
                "[" + variantJson(variant, "500.00") + "]")).andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Fijo mayor", "FIXED_PRICE", null, null, null, start, end, null,
                "[" + variantJson(variant, "600.00") + "]")).andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Fijo sin precio", "FIXED_PRICE", null, null, null, start, end, null,
                variantsJson(variant))).andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Monto igual al precio", "AMOUNT_OFF", "500", null, null, start, end, null,
                variantsJson(variant))).andExpect(status().isBadRequest());
        postJson(admin, "/api/promotions", promotionJson("Precio en un porcentaje", "PERCENT_OFF", "10", null, null, start, end, null,
                "[" + variantJson(variant, "100.00") + "]")).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ activacion y edicion

    @Test
    void activate_needsVariants_andFixedPriceNeedsAPriceOnEachVariant() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("500.00");

        String empty = createPromotion(admin, promotionJson("Vacia", "PERCENT_OFF", "10", null, null, start, end, null, null));
        postEmpty(admin, "/api/promotions/" + empty + "/activate").andExpect(status().isConflict());

        String full = createPromotion(admin, promotionJson("Llena", "PERCENT_OFF", "10", null, null, start, end, null, variantsJson(variant)));
        postEmpty(admin, "/api/promotions/" + full + "/activate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        postEmpty(admin, "/api/promotions/" + full + "/deactivate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        // Pasar a precio fijo deja variantes sin precio: no se puede activar hasta completarlas
        putJson(admin, "/api/promotions/" + full, promotionJson("Llena", "FIXED_PRICE", null, null, null, start, end, null, null))
                .andExpect(status().isOk());
        postEmpty(admin, "/api/promotions/" + full + "/activate").andExpect(status().isConflict());
        postJson(admin, "/api/promotions/" + full + "/variants", "{\"variants\":[" + variantJson(variant, "400.00") + "]}")
                .andExpect(status().isOk());
        postEmpty(admin, "/api/promotions/" + full + "/activate").andExpect(status().isOk());
    }

    @Test
    void activate_inTheFuture_isScheduled() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("500.00");
        String promotion = createPromotion(admin, promotionJson("Futura", "PERCENT_OFF", "10", null, null,
                now().plusDays(2), now().plusDays(3), null, variantsJson(variant)));

        postEmpty(admin, "/api/promotions/" + promotion + "/activate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));
    }

    @Test
    void update_changesTheDefinition_keepsTheVariants_andRevalidates() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("500.00");
        String promotion = createPromotion(admin, promotionJson("Original", "PERCENT_OFF", "10", null, null, start, end, null, variantsJson(variant)));

        putJson(admin, "/api/promotions/" + promotion, promotionJson("Editada", "AMOUNT_OFF", "100", null, null, start, end.plusDays(1), null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Editada"))
                .andExpect(jsonPath("$.type").value("AMOUNT_OFF"))
                .andExpect(jsonPath("$.discountValue").value(100.00))
                .andExpect(jsonPath("$.variants", hasSize(1)));

        // 500 no es menor que el precio de la variante
        putJson(admin, "/api/promotions/" + promotion, promotionJson("Editada", "AMOUNT_OFF", "500", null, null, start, end, null, null))
                .andExpect(status().isBadRequest());
        putJson(admin, "/api/promotions/" + promotion, promotionJson("Editada", "BUY_X_PAY_Y", "10", 2, 1, start, end, null, null))
                .andExpect(status().isBadRequest());
    }

    @Test
    void update_canMoveAPromotionIntoAndOutOfACampaign_respectingTheWindow() throws Exception {
        String admin = adminToken();
        String campaign = createCampaign(admin, "Camp", now().minusDays(1), now().plusDays(2));
        ProductVariantEntity variant = wine("500.00");
        String promotion = createPromotion(admin, promotionJson("Independiente", "PERCENT_OFF", "10", null, null,
                now().minusHours(2), now().plusDays(1), null, variantsJson(variant)));

        // Termina despues que la campana
        putJson(admin, "/api/promotions/" + promotion, promotionJson("Independiente", "PERCENT_OFF", "10", null, null,
                now().minusHours(2), now().plusDays(5), campaign, null)).andExpect(status().isConflict());
        putJson(admin, "/api/promotions/" + promotion, promotionJson("Dentro", "PERCENT_OFF", "10", null, null,
                now().minusHours(2), now().plusDays(1), campaign, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campaignId").value(campaign));
        putJson(admin, "/api/promotions/" + promotion, promotionJson("Otra vez libre", "PERCENT_OFF", "10", null, null,
                now().minusHours(2), now().plusDays(5), null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campaignId").doesNotExist());
    }

    @Test
    void editingAnActivePromotionKeepsItConsistent() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("500.00");
        String promotion = createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, end, null, variantsJson(variant)));
        activatePromotion(admin, promotion);

        putJson(admin, "/api/promotions/" + promotion, promotionJson("P", "FIXED_PRICE", null, null, null, start, end, null, null))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/promotions/" + promotion).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.type").value("PERCENT_OFF"));
    }

    @Test
    void list_filtersByStateCampaignAndIndependence() throws Exception {
        String admin = adminToken();
        String campaign = createCampaign(admin, "Para listar", now().minusDays(1), now().plusDays(5));
        ProductVariantEntity variant = wine("500.00");
        String inCampaign = createPromotion(admin, promotionJson("En campana", "PERCENT_OFF", "10", null, null, start, end, campaign, variantsJson(variant)));
        createPromotion(admin, promotionJson("Libre", "PERCENT_OFF", "10", null, null, start, end, null, variantsJson(variant)));
        activatePromotion(admin, inCampaign);

        mockMvc.perform(get("/api/promotions").param("campaignId", campaign).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].name").value("En campana"));
        mockMvc.perform(get("/api/promotions").param("campaignId", campaign).param("active", "false").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.content", hasSize(0)));
        mockMvc.perform(get("/api/promotions").param("independent", "true").param("size", "100").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.content[?(@.name=='Libre')]").exists())
                .andExpect(jsonPath("$.content[?(@.name=='En campana')]").doesNotExist());
    }

    // ------------------------------------------------------------------ permisos

    @Test
    void permissions_anonymousIs401_customerIs403_employeeManages() throws Exception {
        ProductVariantEntity variant = wine("500.00");
        String body = promotionJson("Permisos", "PERCENT_OFF", "10", null, null, start, end, null, variantsJson(variant));

        mockMvc.perform(MockMvcRequestBuilders.post("/api/promotions").contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());

        String customer = registerCustomer();
        postJson(customer, "/api/promotions", body).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/promotions").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isForbidden());

        String employee = employeeToken();
        String promotion = createPromotion(employee, body);
        activatePromotion(employee, promotion);
        postEmpty(employee, "/api/promotions/" + promotion + "/deactivate").andExpect(status().isOk());
        putJson(employee, "/api/promotions/" + promotion, body).andExpect(status().isOk());
    }

    @Test
    void unknownPromotionOrCampaign_is404() throws Exception {
        String admin = adminToken();
        String unknown = java.util.UUID.randomUUID().toString();

        mockMvc.perform(get("/api/promotions/" + unknown).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
        postJson(admin, "/api/promotions", promotionJson("Camp inexistente", "PERCENT_OFF", "10", null, null, start, end, unknown, null))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/campaigns/" + unknown).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
    }
}
