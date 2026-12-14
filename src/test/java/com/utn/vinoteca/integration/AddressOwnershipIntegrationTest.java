package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Un cliente solo puede ver, cambiar y usar sus propias direcciones. */
class AddressOwnershipIntegrationTest extends AbstractHttpIntegrationTest {

    @Test
    void anotherCustomer_cannotReadUpdateOrDeleteMyAddress() throws Exception {
        String owner = registerCustomer();
        String other = registerCustomer();
        String addressId = createAddress(owner);

        mockMvc.perform(get("/api/addresses/{id}", addressId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/addresses/{id}", addressId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressJson("Robada", null)))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/addresses/{id}", addressId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden());

        // Sigue intacta para su dueno.
        mockMvc.perform(get("/api/addresses/{id}", addressId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.street").value("Calle Falsa"));
    }

    @Test
    void aCustomerCannotListAnotherCustomersAddresses_norAllOfThem() throws Exception {
        String owner = registerCustomer();
        String other = registerCustomer();
        createAddress(owner);

        String ownerUserId = userIdOf(owner);

        mockMvc.perform(get("/api/addresses/user/{id}", ownerUserId).header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden());

        // El listado completo es solo para quien tiene ADDRESS_LIST (administracion).
        mockMvc.perform(get("/api/addresses").header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/addresses/user/{id}", ownerUserId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void anAddressCannotBeAssignedToAnotherUser() throws Exception {
        String owner = registerCustomer();
        String other = registerCustomer();
        String victimId = userIdOf(other);

        mockMvc.perform(post("/api/addresses")
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressJson("Calle Falsa", victimId)))
                .andExpect(status().isForbidden());

        String addressId = createAddress(owner);
        mockMvc.perform(put("/api/addresses/{id}", addressId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressJson("Calle Falsa", victimId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void anotherCustomersAddress_cannotBeUsedInACheckout() throws Exception {
        String owner = registerCustomer();
        String buyer = registerCustomer();
        String ownersAddress = createAddress(owner);
        ProductVariantEntity variant = createVariant(5);

        mockMvc.perform(post("/api/carts/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(buyer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "DELIVERY")
                        .param("addressId", ownersAddress))
                .andExpect(status().isConflict());

        // La compra fallida no toco el stock.
        org.assertj.core.api.Assertions.assertThat(currentStock(variant)).isEqualTo(5);
    }

    @Test
    void addressEndpoints_requireAuthentication() throws Exception {
        mockMvc.perform(get("/api/addresses/{id}", UUID.randomUUID())).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/addresses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addressJson("Calle Falsa", null)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aMissingOrInvalidAddress_isRejected() throws Exception {
        String customer = registerCustomer();

        mockMvc.perform(get("/api/addresses/{id}", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/addresses")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"street\": \"\", \"streetNumber\": \"1\", \"city\": \"X\", \"zipCode\": \"1\"}"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------- helpers

    private String createAddress(String token) throws Exception {
        ResultActions result = mockMvc.perform(post("/api/addresses")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(addressJson("Calle Falsa", null)));

        result.andExpect(status().isCreated());
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.externalId");
    }

    private String userIdOf(String token) throws Exception {
        String body = mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.externalId");
    }

    private static String addressJson(String street, String userExternalId) {
        return """
                {"street": "%s", "streetNumber": "123", "city": "Rosario", "zipCode": "2000", "countryCode": "AR", "latitude": -38.0055, "longitude": -57.5426, "locationConfirmed": true,
                 "userExternalId": %s}
                """.formatted(street, userExternalId == null ? "null" : "\"" + userExternalId + "\"");
    }
}
