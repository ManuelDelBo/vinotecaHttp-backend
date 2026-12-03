package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.stream.Collectors;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Utilidades de los tests de campanas y promociones (siempre por la API real, con permisos y MySQL). */
abstract class AbstractPromotionIntegrationTest extends AbstractHttpIntegrationTest {

    protected static LocalDateTime now() {
        return LocalDateTime.now(AppTime.ARGENTINA).truncatedTo(ChronoUnit.SECONDS);
    }

    protected String employeeToken() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";

        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email).name("Empleado").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());

        return login(email, PASSWORD);
    }

    /** {"variantId": "...", "fixedPrice": ...} */
    protected static String variantJson(ProductVariantEntity variant, String fixedPrice) {
        return "{\"variantId\":\"" + variant.getExternalId() + "\""
                + (fixedPrice == null ? "" : ",\"fixedPrice\":" + fixedPrice) + "}";
    }

    protected static String variantsJson(ProductVariantEntity... variants) {
        return Arrays.stream(variants).map(variant -> variantJson(variant, null)).collect(Collectors.joining(",", "[", "]"));
    }

    /** Campana con la casilla «enviar email al publicar» (nulo = no se envia el campo). */
    protected static String campaignJson(String name, String slug, LocalDateTime start, LocalDateTime end, Boolean sendEmailOnPublish) {
        String base = campaignJson(name, slug, start, end);

        return sendEmailOnPublish == null ? base
                : base.substring(0, base.length() - 1) + ",\"sendEmailOnPublish\":" + sendEmailOnPublish + "}";
    }

    protected static String campaignJson(String name, String slug, LocalDateTime start, LocalDateTime end) {
        return "{\"name\":\"" + name + "\"" + (slug == null ? "" : ",\"slug\":\"" + slug + "\"")
                + ",\"description\":\"Descripcion\",\"startAt\":\"" + start + "\",\"endAt\":\"" + end + "\"}";
    }

    protected static String promotionJson(String name, String type, String value, Integer buy, Integer pay,
                                          LocalDateTime start, LocalDateTime end, String campaignId, String variants) {
        return "{\"name\":\"" + name + "\",\"type\":\"" + type + "\""
                + (value == null ? "" : ",\"discountValue\":" + value)
                + (buy == null ? "" : ",\"buyQty\":" + buy)
                + (pay == null ? "" : ",\"payQty\":" + pay)
                + ",\"startAt\":\"" + start + "\",\"endAt\":\"" + end + "\""
                + (campaignId == null ? "" : ",\"campaignId\":\"" + campaignId + "\"")
                + (variants == null ? "" : ",\"variants\":" + variants) + "}";
    }

    protected ResultActions postJson(String token, String url, String body) throws Exception {
        return mockMvc.perform(post(url).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    protected ResultActions putJson(String token, String url, String body) throws Exception {
        return mockMvc.perform(put(url).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    protected ResultActions postEmpty(String token, String url) throws Exception {
        return mockMvc.perform(post(url).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    protected String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** Crea una campana (inactiva) y devuelve su ID externo. */
    protected String createCampaign(String token, String name, LocalDateTime start, LocalDateTime end) throws Exception {
        return idOf(postJson(token, "/api/campaigns", campaignJson(name, null, start, end)).andExpect(status().isCreated()));
    }

    /** Crea una promocion (inactiva) y devuelve su ID externo. */
    protected String createPromotion(String token, String body) throws Exception {
        return idOf(postJson(token, "/api/promotions", body).andExpect(status().isCreated()));
    }

    protected void activatePromotion(String token, String id) throws Exception {
        postEmpty(token, "/api/promotions/" + id + "/activate").andExpect(status().isOk());
    }

    protected void activateCampaign(String token, String id) throws Exception {
        postEmpty(token, "/api/campaigns/" + id + "/activate").andExpect(status().isOk());
    }

    /** Variante de un producto nuevo con el precio indicado. */
    protected ProductVariantEntity wine(String price) {
        ProductVariantEntity created = createVariant(100);

        return transaction().execute(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(created.getId()).orElseThrow();
            managed.setPrice(new java.math.BigDecimal(price));
            return productVariantRepository.save(managed);
        });
    }

    /** Desactiva la variante (o el producto) directamente en la base. */
    protected void setVariantActive(ProductVariantEntity variant, boolean active) {
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(variant.getId()).orElseThrow();
            managed.setActive(active);
            productVariantRepository.save(managed);
        });
    }

    protected void setProductActive(ProductVariantEntity variant, boolean active) {
        transaction().executeWithoutResult(status -> {
            var product = productVariantRepository.findById(variant.getId()).orElseThrow().getProduct();
            product.setActive(active);
            productRepository.save(product);
        });
    }
}
