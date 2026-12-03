package com.utn.corralon.integration;

import com.utn.corralon.features.campaign.entity.CampaignEntity;
import com.utn.corralon.features.campaign.repository.CampaignRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 3: consultas PUBLICAS (sin sesion) de campanas y promociones. Solo muestra lo vigente y con descuento real, y
 * nada administrativo.
 */
class PublicPromotionCatalogIntegrationTest extends AbstractPromotionIntegrationTest {

    @Autowired
    private CampaignRepository campaignRepository;

    private String publishedCampaign(String admin, String name, String slug, ProductVariantEntity variant) throws Exception {
        String campaign = idOf(postJson(admin, "/api/campaigns", campaignJson(name, slug, now().minusDays(1), now().plusDays(5)))
                .andExpect(status().isCreated()));
        activatePromotion(admin, createPromotion(admin, promotionJson("Promo de " + name, "PERCENT_OFF", "20", null, null,
                now().minusHours(1), now().plusDays(2), campaign, variantsJson(variant))));
        activateCampaign(admin, campaign);
        return campaign;
    }

    @Test
    void currentCampaigns_arePublic_andShowOnlyPublishedCurrentOnes() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String visible = "visible-" + shortId();
        publishedCampaign(admin, "Visible", visible, variant);

        // Sin publicar
        String draftSlug = "borrador-" + shortId();
        postJson(admin, "/api/campaigns", campaignJson("Borrador", draftSlug, now().minusDays(1), now().plusDays(5)))
                .andExpect(status().isCreated());

        // Publicada pero todavia no empezo
        String futureSlug = "futura-" + shortId();
        String future = idOf(postJson(admin, "/api/campaigns", campaignJson("Futura", futureSlug, now().plusDays(2), now().plusDays(5)))
                .andExpect(status().isCreated()));
        createPromotion(admin, promotionJson("PF", "PERCENT_OFF", "10", null, null, now().plusDays(2), now().plusDays(3), future, variantsJson(variant)));
        activateCampaign(admin, future);

        mockMvc.perform(get("/api/catalog/campaigns"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.slug=='" + visible + "')]").exists())
                .andExpect(jsonPath("$[?(@.slug=='" + draftSlug + "')]").doesNotExist())
                .andExpect(jsonPath("$[?(@.slug=='" + futureSlug + "')]").doesNotExist())
                // Nada administrativo en la respuesta publica
                .andExpect(content().string(not(containsString("sendEmailOnPublish"))))
                .andExpect(content().string(not(containsString("emailOutcome"))))
                .andExpect(content().string(not(containsString("\"active\""))));
    }

    @Test
    void campaignDetail_showsItsCurrentPromotionsWithRealDiscounts() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String slug = "detalle-" + shortId();
        String campaign = publishedCampaign(admin, "Detalle", slug, variant);

        // Una segunda promocion de la campana que todavia no empezo no se muestra
        createPromotion(admin, promotionJson("Proxima", "PERCENT_OFF", "40", null, null, now().plusDays(1), now().plusDays(2), campaign, variantsJson(variant)));

        mockMvc.perform(get("/api/catalog/campaigns/" + slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Detalle"))
                .andExpect(jsonPath("$.promotions", hasSize(1)))
                .andExpect(jsonPath("$.promotions[0].detail").value("20 %"))
                .andExpect(jsonPath("$.promotions[0].campaignSlug").value(slug))
                .andExpect(jsonPath("$.promotions[0].variants[0].variantId").value(variant.getExternalId().toString()))
                .andExpect(jsonPath("$.promotions[0].variants[0].previewQuantity").value(1))
                .andExpect(jsonPath("$.promotions[0].variants[0].previewOriginalTotal").value(1000.00))
                .andExpect(jsonPath("$.promotions[0].variants[0].previewFinalTotal").value(800.00))
                .andExpect(jsonPath("$.promotions[0].variants[0].previewDiscount").value(200.00));
    }

    @Test
    void campaignDetail_is404WhenUnpublishedExpiredOrUnknown() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String slug = "caduca-" + shortId();
        String campaign = publishedCampaign(admin, "Caduca", slug, variant);

        mockMvc.perform(get("/api/catalog/campaigns/" + slug)).andExpect(status().isOk());
        mockMvc.perform(get("/api/catalog/campaigns/no-existe-" + shortId())).andExpect(status().isNotFound());

        postEmpty(admin, "/api/campaigns/" + campaign + "/deactivate").andExpect(status().isOk());
        mockMvc.perform(get("/api/catalog/campaigns/" + slug)).andExpect(status().isNotFound());

        postEmpty(admin, "/api/campaigns/" + campaign + "/activate").andExpect(status().isOk());
        transaction().executeWithoutResult(status -> {
            CampaignEntity entity = campaignRepository.findByExternalId(UUID.fromString(campaign)).orElseThrow();
            entity.setStartAt(now().minusDays(3));
            entity.setEndAt(now().minusSeconds(1));
            campaignRepository.save(entity);
        });
        mockMvc.perform(get("/api/catalog/campaigns/" + slug)).andExpect(status().isNotFound());
    }

    @Test
    void independentPromotions_listsOnlyCurrentOnesWithoutCampaign() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        activatePromotion(admin, createPromotion(admin, promotionJson("Suelta publica", "AMOUNT_OFF", "100", null, null,
                now().minusHours(1), now().plusDays(1), null, variantsJson(variant))));
        createPromotion(admin, promotionJson("Suelta borrador", "AMOUNT_OFF", "100", null, null,
                now().minusHours(1), now().plusDays(1), null, variantsJson(variant)));
        publishedCampaign(admin, "Otra", "otra-" + shortId(), wine("500.00"));

        mockMvc.perform(get("/api/catalog/promotions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name=='Suelta publica')]").exists())
                .andExpect(jsonPath("$[?(@.name=='Suelta borrador')]").doesNotExist())
                .andExpect(jsonPath("$[?(@.name=='Promo de Otra')]").doesNotExist());
    }

    @Test
    void variantPromotions_listsTheApplicableOnesAndHidesPromotionsWithoutRealDiscount() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        activatePromotion(admin, createPromotion(admin, promotionJson("Aplica", "PERCENT_OFF", "10", null, null,
                now().minusHours(1), now().plusDays(1), null, variantsJson(variant))));
        activatePromotion(admin, createPromotion(admin, promotionJson("2x1", "BUY_X_PAY_Y", null, 2, 1,
                now().minusHours(1), now().plusDays(1), null, variantsJson(variant))));

        // El precio sube despues de crear la promocion de precio fijo: ahora el precio fijo no mejora nada
        ProductVariantEntity other = wine("1000.00");
        activatePromotion(admin, createPromotion(admin, promotionJson("Fijo", "FIXED_PRICE", null, null, null,
                now().minusHours(1), now().plusDays(1), null, "[" + variantJson(other, "900.00") + "]")));
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(other.getId()).orElseThrow();
            managed.setPrice(new java.math.BigDecimal("800.00"));
            productVariantRepository.save(managed);
        });

        mockMvc.perform(get("/api/catalog/promotions/variants/" + variant.getExternalId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[?(@.name=='2x1')].variants[0].previewQuantity").value(2))
                .andExpect(jsonPath("$[?(@.name=='2x1')].variants[0].previewFinalTotal").value(1000.00));

        mockMvc.perform(get("/api/catalog/promotions/variants/" + other.getExternalId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/api/catalog/promotions/variants/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void publicEndpointsNeverRequireASession_andAdminOnesDo() throws Exception {
        mockMvc.perform(get("/api/catalog/campaigns")).andExpect(status().isOk());
        mockMvc.perform(get("/api/catalog/promotions")).andExpect(status().isOk());
        mockMvc.perform(get("/api/campaigns")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/promotions")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ cantidad de promociones visibles

    /** Campana vigente (publicada) sin promociones activadas todavia: crea la campana, le asocia las promociones y la publica. */
    private String campaignWithPromotions(String admin, String slug, String... promotionBodies) throws Exception {
        String campaign = idOf(postJson(admin, "/api/campaigns", campaignJson("Camp " + slug, slug, now().minusDays(1), now().plusDays(5)))
                .andExpect(status().isCreated()));
        for (String body : promotionBodies) {
            createPromotion(admin, body.replace("CAMPAIGN_ID", campaign));
        }
        activateCampaign(admin, campaign);
        return campaign;
    }

    @Test
    void campaignListing_countsOnlyTheVisiblePromotions_notTheAssociatedOnes() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String slug = "conteo-" + shortId();
        String start = now().minusHours(1).toString();
        String end = now().plusDays(2).toString();

        String campaign = campaignWithPromotions(admin, slug,
                // Visible: activa, vigente y con descuento real
                "{\"name\":\"Visible 1\",\"type\":\"PERCENT_OFF\",\"discountValue\":10,\"startAt\":\"" + start + "\",\"endAt\":\"" + end
                        + "\",\"campaignId\":\"CAMPAIGN_ID\",\"variants\":" + variantsJson(variant) + "}",
                "{\"name\":\"Visible 2\",\"type\":\"BUY_X_PAY_Y\",\"buyQty\":2,\"payQty\":1,\"startAt\":\"" + start + "\",\"endAt\":\"" + end
                        + "\",\"campaignId\":\"CAMPAIGN_ID\",\"variants\":" + variantsJson(variant) + "}",
                // Asociada pero sin activar
                "{\"name\":\"Borrador\",\"type\":\"PERCENT_OFF\",\"discountValue\":50,\"startAt\":\"" + start + "\",\"endAt\":\"" + end
                        + "\",\"campaignId\":\"CAMPAIGN_ID\",\"variants\":" + variantsJson(variant) + "}",
                // Activa pero todavia no empezo
                "{\"name\":\"Futura\",\"type\":\"PERCENT_OFF\",\"discountValue\":30,\"startAt\":\"" + now().plusDays(1) + "\",\"endAt\":\"" + now().plusDays(3)
                        + "\",\"campaignId\":\"CAMPAIGN_ID\",\"variants\":" + variantsJson(variant) + "}");

        String[] ids = promotionIdsOf(admin, campaign);
        activatePromotion(admin, ids[0]);
        activatePromotion(admin, ids[1]);
        activatePromotion(admin, ids[3]);

        mockMvc.perform(get("/api/catalog/campaigns"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.slug=='" + slug + "')].promotionCount").value(2))
                // El listado nunca trae el detalle: solo la cantidad
                .andExpect(jsonPath("$[?(@.slug=='" + slug + "')].promotions").value(org.hamcrest.Matchers.contains(org.hamcrest.Matchers.hasSize(0))));

        mockMvc.perform(get("/api/catalog/campaigns/" + slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.promotionCount").value(2))
                .andExpect(jsonPath("$.promotions", hasSize(2)));
    }

    @Test
    void aCampaignWhosePromotionsAreNotVisible_isHiddenFromTheListing_butItsDetailStillAnswers() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String slug = "vacia-" + shortId();

        // La campana se publica (tiene una promocion) pero la promocion nunca se activa
        campaignWithPromotions(admin, slug,
                promotionJson("Sin activar", "PERCENT_OFF", "10", null, null, now().minusHours(1), now().plusDays(2), "CAMPAIGN_ID", variantsJson(variant)));

        mockMvc.perform(get("/api/catalog/campaigns"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.slug=='" + slug + "')]").doesNotExist());

        mockMvc.perform(get("/api/catalog/campaigns/" + slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.promotionCount").value(0))
                .andExpect(jsonPath("$.promotions", hasSize(0)));
    }

    @Test
    void aCampaignAppearsAndDisappearsFromTheListingWithTheRealDiscount() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String slug = "visibilidad-" + shortId();
        String campaign = campaignWithPromotions(admin, slug,
                promotionJson("Unica", "PERCENT_OFF", "10", null, null, now().minusHours(1), now().plusDays(2), "CAMPAIGN_ID", variantsJson(variant)));
        activatePromotion(admin, promotionIdsOf(admin, campaign)[0]);

        mockMvc.perform(get("/api/catalog/campaigns")).andExpect(jsonPath("$[?(@.slug=='" + slug + "')].promotionCount").value(1));

        // Si la unica variante deja de estar activa, ya no hay descuento real que mostrar
        setVariantActive(variant, false);
        mockMvc.perform(get("/api/catalog/campaigns")).andExpect(jsonPath("$[?(@.slug=='" + slug + "')]").doesNotExist());
        mockMvc.perform(get("/api/catalog/campaigns/" + slug)).andExpect(jsonPath("$.promotionCount").value(0));

        setVariantActive(variant, true);
        mockMvc.perform(get("/api/catalog/campaigns")).andExpect(jsonPath("$[?(@.slug=='" + slug + "')].promotionCount").value(1));
    }

    @Test
    void theCountNeverExposesAdministrativeData() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = wine("1000.00");
        String slug = "publica-" + shortId();
        String campaign = campaignWithPromotions(admin, slug,
                promotionJson("Unica", "PERCENT_OFF", "10", null, null, now().minusHours(1), now().plusDays(2), "CAMPAIGN_ID", variantsJson(variant)));
        activatePromotion(admin, promotionIdsOf(admin, campaign)[0]);

        mockMvc.perform(get("/api/catalog/campaigns"))
                .andExpect(content().string(not(containsString("sendEmailOnPublish"))))
                .andExpect(content().string(not(containsString("emailOutcome"))))
                .andExpect(content().string(not(containsString("\"active\""))));
    }

    /** IDs externos de las promociones de la campana, en el orden en que se crearon. */
    private String[] promotionIdsOf(String admin, String campaign) throws Exception {
        String body = mockMvc.perform(get("/api/promotions").param("campaignId", campaign).param("sort", "id,asc")
                        .header(org.springframework.http.HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.List<String> ids = com.jayway.jsonpath.JsonPath.read(body, "$.content[*].id");

        return ids.toArray(new String[0]);
    }
}
