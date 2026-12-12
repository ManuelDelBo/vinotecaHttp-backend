package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Los mas vendidos publicos, contra MySQL real (aislado): ventas pagadas, sin sesion y sin cifras. */
class BestSellersIntegrationTest extends AbstractHttpIntegrationTest {

    @Test
    void aVisitorSeesOnlySoldProducts_withoutSalesFigures() throws Exception {
        String customer = registerCustomer();
        ProductVariantEntity sold = createVariant(500);
        ProductVariantEntity unsold = createVariant(5);

        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + sold.getExternalId() + "\", \"quantity\": 400}"))
                .andExpect(status().isOk());
        String order = JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.externalId");
        mockMvc.perform(post("/api/payments/pay").header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\": \"" + order + "\", \"paymentMethod\": \"TRANSFER\"}"))
                .andExpect(status().isOk());
        confirmPayment(order);

        String body = mockMvc.perform(get("/api/catalog/products/best-sellers?limit=20"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        List<String> names = JsonPath.read(body, "$[*].name");
        List<Map<String, Object>> rows = JsonPath.read(body, "$");

        String soldName = transaction().execute(s ->
                productVariantRepository.findById(sold.getId()).orElseThrow().getProduct().getName());
        String unsoldName = transaction().execute(s ->
                productVariantRepository.findById(unsold.getId()).orElseThrow().getProduct().getName());
        assertThat(names).contains(soldName).doesNotContain(unsoldName);
        assertThat(rows).allSatisfy(row -> assertThat(row).doesNotContainKeys("units", "sales"));
    }
}
