package com.utn.vinoteca.integration;

import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.time.LocalDateTime;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Etapa 3: administracion de campanas (reglas de negocio, permisos y portada) contra MySQL real. */
class CampaignAdminIntegrationTest extends AbstractPromotionIntegrationTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    @Test
    void create_savesInactiveWithAGeneratedSlugAndTheDatesAsSent() throws Exception {
        String admin = adminToken();
        LocalDateTime start = now().plusDays(1);
        LocalDateTime end = now().plusDays(8);

        postJson(admin, "/api/campaigns", campaignJson("Fin de Semana Ñandú", null, start, end))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("fin-de-semana-nandu"))
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.promotionCount").value(0))
                .andExpect(jsonPath("$.startAt", startsWith(start.toString().substring(0, 16))))
                // «Enviar email al publicar» viene desmarcada por defecto
                .andExpect(jsonPath("$.sendEmailOnPublish").value(false))
                .andExpect(jsonPath("$.emailOutcome").doesNotExist());
    }

    @Test
    void create_withTheSameNameGeneratesADifferentSlug_andAnExplicitDuplicateIsRejected() throws Exception {
        String admin = adminToken();
        String name = "Hot Sale " + shortId();

        postJson(admin, "/api/campaigns", campaignJson(name, null, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isCreated());
        postJson(admin, "/api/campaigns", campaignJson(name, null, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug", containsString("-2")));

        String slug = "slug-" + shortId();
        postJson(admin, "/api/campaigns", campaignJson("Una", slug, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isCreated());
        postJson(admin, "/api/campaigns", campaignJson("Otra", slug, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isConflict());
    }

    @Test
    void create_validatesSlugFormatAndDates() throws Exception {
        String admin = adminToken();

        postJson(admin, "/api/campaigns", campaignJson("Mal slug", "Con Espacios", now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/campaigns", campaignJson("Fechas", null, now().plusDays(2), now().plusDays(1)))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/campaigns", campaignJson("Mismo instante", null, now().plusDays(1), now().plusDays(1)))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/campaigns", campaignJson("Vencida", null, now().minusDays(5), now().minusDays(1)))
                .andExpect(status().isBadRequest());
        postJson(admin, "/api/campaigns", "{\"name\":\"\",\"startAt\":\"" + now().plusDays(1) + "\",\"endAt\":\"" + now().plusDays(2) + "\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void cannotBePublishedWithoutAtLeastOnePromotion() throws Exception {
        String admin = adminToken();
        String campaign = createCampaign(admin, "Sin promos", now().minusDays(1), now().plusDays(5));

        postEmpty(admin, "/api/campaigns/" + campaign + "/activate")
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("sin promociones")));

        ProductVariantEntity variant = wine("100.00");
        createPromotion(admin, promotionJson("Promo", "PERCENT_OFF", "10", null, null,
                now().minusDays(1), now().plusDays(2), campaign, variantsJson(variant)));

        postEmpty(admin, "/api/campaigns/" + campaign + "/activate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.promotionCount").value(1));

        postEmpty(admin, "/api/campaigns/" + campaign + "/deactivate")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void anExpiredCampaignCannotBePublished() throws Exception {
        String admin = adminToken();
        LocalDateTime start = now().minusDays(10);
        String campaign = createCampaign(admin, "Corta", start, now().plusSeconds(60));
        ProductVariantEntity variant = wine("100.00");
        createPromotion(admin, promotionJson("P", "PERCENT_OFF", "10", null, null, start, now().plusSeconds(30), campaign,
                variantsJson(variant)));

        // La vigencia se reduce al pasado por la base (la API no permite vencimientos pasados): simula que el tiempo paso.
        transaction().executeWithoutResult(status -> {
            var entity = campaignRepositoryForTests().findByExternalId(java.util.UUID.fromString(campaign)).orElseThrow();
            entity.setEndAt(now().minusMinutes(1));
            entity.setStartAt(now().minusDays(1));
            campaignRepositoryForTests().save(entity);
        });

        postEmpty(admin, "/api/campaigns/" + campaign + "/activate")
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("venci")));
    }

    @Test
    void promotionsMustStayInsideTheCampaignWindow_whenCreatingAndWhenShrinkingTheCampaign() throws Exception {
        String admin = adminToken();
        LocalDateTime start = now().plusDays(1);
        LocalDateTime end = now().plusDays(10);
        String campaign = createCampaign(admin, "Ventana", start, end);
        ProductVariantEntity variant = wine("100.00");

        // Empieza antes que la campana
        postJson(admin, "/api/promotions", promotionJson("Antes", "PERCENT_OFF", "10", null, null,
                start.minusHours(1), end, campaign, null)).andExpect(status().isConflict());
        // Termina despues que la campana
        postJson(admin, "/api/promotions", promotionJson("Despues", "PERCENT_OFF", "10", null, null,
                start, end.plusHours(1), campaign, null)).andExpect(status().isConflict());
        // Justo en los bordes: permitido
        createPromotion(admin, promotionJson("Exacta", "PERCENT_OFF", "10", null, null, start, end, campaign, variantsJson(variant)));

        // Achicar la campana por debajo de la promocion se rechaza y la deja como estaba
        putJson(admin, "/api/campaigns/" + campaign, campaignJson("Ventana", null, start, end.minusDays(1)))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("Exacta")));
        mockMvc.perform(get("/api/campaigns/" + campaign).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.endAt", startsWith(end.toString().substring(0, 16))));

        // Ampliarla si se puede
        putJson(admin, "/api/campaigns/" + campaign, campaignJson("Ventana", null, start.minusDays(1), end.plusDays(1)))
                .andExpect(status().isOk());
    }

    @Test
    void updateKeepsTheSlugWhenOmitted_andChangesItWhenGiven() throws Exception {
        String admin = adminToken();
        String slug = "original-" + shortId();
        String campaign = idOf(postJson(admin, "/api/campaigns", campaignJson("Nombre", slug, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isCreated()));

        putJson(admin, "/api/campaigns/" + campaign, campaignJson("Nombre nuevo", null, now().plusDays(1), now().plusDays(2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Nombre nuevo"))
                .andExpect(jsonPath("$.slug").value(slug));

        putJson(admin, "/api/campaigns/" + campaign, campaignJson("Nombre nuevo", slug + "-v2", now().plusDays(1), now().plusDays(2)))
                .andExpect(jsonPath("$.slug").value(slug + "-v2"));
    }

    @Test
    void coverImage_isStoredServedAndReplaced() throws Exception {
        String admin = adminToken();
        String campaign = createCampaign(admin, "Con portada", now().plusDays(1), now().plusDays(2));

        String first = com.jayway.jsonpath.JsonPath.read(mockMvc.perform(MockMvcRequestBuilders.multipart("/api/campaigns/{id}/cover", campaign)
                        .file(new MockMultipartFile("file", "portada.png", "image/png", PNG))
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverImageUrl", startsWith("https://res.cloudinary.com/")))
                .andReturn().getResponse().getContentAsString(), "$.coverImageUrl");

        // Un archivo que no es imagen (aunque diga serlo) se rechaza y no cambia la portada
        mockMvc.perform(MockMvcRequestBuilders.multipart("/api/campaigns/{id}/cover", campaign)
                        .file(new MockMultipartFile("file", "falso.png", "image/png", "no soy una imagen".getBytes()))
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/campaigns/" + campaign).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(jsonPath("$.coverImageUrl").value(first));

        mockMvc.perform(delete("/api/campaigns/{id}/cover", campaign).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.coverImageUrl").doesNotExist());
    }

    @Test
    void list_filtersByActiveAndPaginates() throws Exception {
        String admin = adminToken();
        String slugA = "lista-a-" + shortId();
        postJson(admin, "/api/campaigns", campaignJson("A", slugA, now().plusDays(1), now().plusDays(2))).andExpect(status().isCreated());

        mockMvc.perform(get("/api/campaigns").param("active", "true").param("size", "5")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray());

        mockMvc.perform(get("/api/campaigns").param("active", "false").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page.size").value(1));
    }

    // ------------------------------------------------------------------ permisos

    @Test
    void permissions_anonymousIs401_customerIs403_employeeManagesButCannotSendEmail() throws Exception {
        String campaignBody = campaignJson("Permisos", null, now().plusDays(1), now().plusDays(2));

        mockMvc.perform(MockMvcRequestBuilders.post("/api/campaigns").contentType("application/json").content(campaignBody))
                .andExpect(status().isUnauthorized());

        String customer = registerCustomer();
        postJson(customer, "/api/campaigns", campaignBody).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/campaigns").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isForbidden());

        String employee = employeeToken();
        String campaign = idOf(postJson(employee, "/api/campaigns", campaignBody).andExpect(status().isCreated()));
        postEmpty(employee, "/api/campaigns/" + campaign + "/deactivate").andExpect(status().isOk());
        // Ya no existen los endpoints de correo independiente (audiencia, envio manual, estado): ni siquiera ADMIN los tiene.
        String admin = adminToken();
        mockMvc.perform(get("/api/campaigns/email-audience").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().is4xxClientError());
        postJson(admin, "/api/campaigns/" + campaign + "/email", "{\"expectedRecipients\":1,\"resend\":false}")
                .andExpect(status().is4xxClientError());
        mockMvc.perform(get("/api/campaigns/" + campaign + "/email").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().is4xxClientError());
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.utn.vinoteca.features.campaign.repository.CampaignRepository campaignRepository;

    private com.utn.vinoteca.features.campaign.repository.CampaignRepository campaignRepositoryForTests() {
        return campaignRepository;
    }
}
