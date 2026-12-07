package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.campaign.repository.CampaignRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.promotion.repository.PromotionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Campanas y promociones vencidas: que se publica, que se puede editar y como vuelven a mostrarse al extenderlas. */
class CampaignExpiryIntegrationTest extends AbstractPromotionIntegrationTest {

    @Autowired
    private PromotionRepository promotionRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Test
    void anExpiredCampaignIsHidden_andShowsAgainOnlyWithACurrentActiveOffer() throws Exception {
        String admin = adminToken();
        Fixture fixture = published(admin);

        expire(fixture);
        assertThat(publicCampaignIds()).doesNotContain(fixture.campaign);
        mockMvc.perform(get("/api/catalog/campaigns/" + fixture.slug)).andExpect(status().isNotFound());

        // Extender la campana no cambia las fechas de sus ofertas: la vencida sigue sin mostrarse.
        LocalDateTime oldEnd = endOf(fixture.promotion);
        extendCampaign(admin, fixture, now().plusDays(10));
        assertThat(endOf(fixture.promotion)).isEqualTo(oldEnd);
        assertThat(publicCampaignIds()).doesNotContain(fixture.campaign);

        // Una oferta nueva nace desactivada: recien al activarla se publican la campana y la oferta.
        String fresh = createPromotion(admin, promotionJson("Nueva", "PERCENT_OFF", "15", null, null,
                now().minusHours(1), now().plusDays(5), fixture.campaign, variantsJson(wine("100.00"))));
        assertThat(publicCampaignIds()).doesNotContain(fixture.campaign);

        activatePromotion(admin, fresh);
        assertThat(publicCampaignIds()).contains(fixture.campaign);
        assertThat(publicOfferIds(fixture.slug)).containsExactly(fresh);
    }

    @Test
    void anExpiredCampaignWithACurrentOfferReappearsAsSoonAsItIsExtended() throws Exception {
        String admin = adminToken();
        Fixture fixture = published(admin);
        transaction().executeWithoutResult(status -> {
            var campaign = campaignRepository.findByExternalId(UUID.fromString(fixture.campaign)).orElseThrow();
            campaign.setEndAt(now().minusMinutes(1));
            campaignRepository.save(campaign);
        });
        assertThat(publicCampaignIds()).doesNotContain(fixture.campaign);

        extendCampaign(admin, fixture, now().plusDays(10));

        assertThat(publicCampaignIds()).contains(fixture.campaign);
        assertThat(publicOfferIds(fixture.slug)).containsExactly(fixture.promotion);
    }

    @Test
    void eachOfferFollowsItsOwnDates_andAnExpiredOneReturnsWhenItIsExtended() throws Exception {
        String admin = adminToken();
        Fixture fixture = published(admin);
        ProductVariantEntity variant = wine("100.00");
        String old = createPromotion(admin, promotionJson("Vieja", "PERCENT_OFF", "10", null, null,
                now().minusDays(2), now().plusDays(1), fixture.campaign, variantsJson(variant)));
        activatePromotion(admin, old);
        expirePromotion(old);

        assertThat(publicCampaignIds()).contains(fixture.campaign);
        assertThat(publicOfferIds(fixture.slug)).containsExactly(fixture.promotion);

        putJson(admin, "/api/promotions/" + old, promotionJson("Vieja", "PERCENT_OFF", "10", null, null,
                now().minusDays(2), now().plusDays(3), fixture.campaign, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertThat(publicOfferIds(fixture.slug)).containsExactlyInAnyOrder(fixture.promotion, old);
    }

    @Test
    void anExpiredActiveOfferCanBeEditedWithoutChangingItsDates_butStaysUnpublished() throws Exception {
        String admin = adminToken();
        Fixture fixture = published(admin);
        expirePromotion(fixture.promotion);
        LocalDateTime start = startOf(fixture.promotion);
        LocalDateTime end = endOf(fixture.promotion);

        putJson(admin, "/api/promotions/" + fixture.promotion, promotionJson("Otro nombre", "PERCENT_OFF", "25", null, null,
                start, end, fixture.campaign, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Otro nombre"))
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        assertThat(publicCampaignIds()).doesNotContain(fixture.campaign);

        // Activarla sigue exigiendo una vigencia futura, y una fecha nueva ya pasada no se acepta.
        postEmpty(admin, "/api/promotions/" + fixture.promotion + "/activate")
                .andExpect(status().isConflict()).andExpect(content().string(containsString("venci")));
        putJson(admin, "/api/promotions/" + fixture.promotion, promotionJson("Otro nombre", "PERCENT_OFF", "25", null, null,
                start, now().minusHours(1), fixture.campaign, null))
                .andExpect(status().isBadRequest());

        // Tambien se puede quitar de la campana (queda independiente).
        putJson(admin, "/api/promotions/" + fixture.promotion, promotionJson("Otro nombre", "PERCENT_OFF", "25", null, null,
                start, end, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campaignId").doesNotExist());
    }

    @Test
    void anOfferOfAnExpiredCampaignCanBeEdited_butNotPublished() throws Exception {
        String admin = adminToken();
        Fixture fixture = published(admin);
        expire(fixture);

        putJson(admin, "/api/promotions/" + fixture.promotion, promotionJson("Corregida", "PERCENT_OFF", "30", null, null,
                startOf(fixture.promotion), endOf(fixture.promotion), fixture.campaign, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Corregida"));

        // La vigencia de la oferta no puede salirse de la de su campana: primero se extiende la campana.
        putJson(admin, "/api/promotions/" + fixture.promotion, promotionJson("Corregida", "PERCENT_OFF", "30", null, null,
                startOf(fixture.promotion), now().plusDays(3), fixture.campaign, null))
                .andExpect(status().isConflict());
        assertThat(publicCampaignIds()).doesNotContain(fixture.campaign);
    }

    @Test
    void publicListingsReturnEveryCurrentOffer_withoutPagination() throws Exception {
        String admin = adminToken();
        Fixture fixture = published(admin);
        ProductVariantEntity variant = wine("100.00");
        for (int i = 0; i < 24; i++) {
            activatePromotion(admin, createPromotion(admin, promotionJson("Extra " + i, "PERCENT_OFF", "10", null, null,
                    now().minusHours(1), now().plusDays(2), fixture.campaign, variantsJson(variant))));
        }

        assertThat(publicOfferIds(fixture.slug)).hasSize(25);
    }

    // ------------------------------------------------------------- ayudas

    private record Fixture(String campaign, String slug, String promotion) {
    }

    /** Campana publicada y vigente con una oferta activa y vigente. */
    private Fixture published(String admin) throws Exception {
        String campaign = createCampaign(admin, "Black " + shortId(), now().minusDays(3), now().plusDays(5));
        String promotion = createPromotion(admin, promotionJson("Base", "PERCENT_OFF", "20", null, null,
                now().minusDays(2), now().plusDays(4), campaign, variantsJson(wine("100.00"))));
        activatePromotion(admin, promotion);
        activateCampaign(admin, campaign);
        String slug = campaignRepository.findByExternalId(UUID.fromString(campaign)).orElseThrow().getSlug();

        return new Fixture(campaign, slug, promotion);
    }

    /** Simula el paso del tiempo (la API no permite fechas de fin pasadas). */
    private void expire(Fixture fixture) {
        expirePromotion(fixture.promotion);
        transaction().executeWithoutResult(status -> {
            var campaign = campaignRepository.findByExternalId(UUID.fromString(fixture.campaign)).orElseThrow();
            campaign.setEndAt(now().minusMinutes(1));
            campaignRepository.save(campaign);
        });
    }

    private void expirePromotion(String id) {
        transaction().executeWithoutResult(status -> {
            var promotion = promotionRepository.findByExternalId(UUID.fromString(id)).orElseThrow();
            promotion.setEndAt(now().minusMinutes(2));
            promotionRepository.save(promotion);
        });
    }

    private LocalDateTime startOf(String promotion) {
        return promotionRepository.findByExternalId(UUID.fromString(promotion)).orElseThrow().getStartAt();
    }

    private LocalDateTime endOf(String promotion) {
        return promotionRepository.findByExternalId(UUID.fromString(promotion)).orElseThrow().getEndAt();
    }

    private void extendCampaign(String admin, Fixture fixture, LocalDateTime end) throws Exception {
        var campaign = campaignRepository.findByExternalId(UUID.fromString(fixture.campaign)).orElseThrow();

        putJson(admin, "/api/campaigns/" + fixture.campaign,
                campaignJson(campaign.getName(), fixture.slug, campaign.getStartAt(), end))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    private List<String> publicCampaignIds() throws Exception {
        return JsonPath.read(mockMvc.perform(get("/api/catalog/campaigns")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$[*].id");
    }

    private List<String> publicOfferIds(String slug) throws Exception {
        return JsonPath.read(mockMvc.perform(get("/api/catalog/campaigns/" + slug)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.promotions[*].id");
    }
}
