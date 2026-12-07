package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.address.entity.AddressEntity;
import com.utn.corralon.features.address.repository.AddressRepository;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ubicacion opcional de las direcciones por HTTP y su copia en los pedidos, con MySQL real. */
class AddressLocationIntegrationTest extends AbstractHttpIntegrationTest {

    /** Lo que manda el Angular actual. */
    private static final String LEGACY = """
            {"street": "San Martín", "streetNumber": "1234", "floor": null, "apartmentNumber": null,
             "city": "Mar del Plata", "zipCode": "B7600XYZ"}""";

    private static final String LOCATED = """
            {"street": "San Martín", "streetNumber": "1234", "city": "Mar del Plata", "zipCode": "B7600XYZ",
             "province": "Buenos Aires", "countryCode": "AR",
             "latitude": -38.00554449, "longitude": -57.5426, "locationConfirmed": true}""";

    @Autowired
    private AddressRepository addresses;
    @Autowired
    private OrderRepository orders;

    @Test
    void theCurrentClientKeepsWorking_andGetsNullsForTheNewFields() throws Exception {
        String customer = registerCustomer();

        String body = save(customer, LEGACY).andExpect(status().isCreated())
                .andExpect(jsonPath("$.province").value(nullValue()))
                .andExpect(jsonPath("$.countryCode").value(nullValue()))
                .andExpect(jsonPath("$.latitude").value(nullValue()))
                .andExpect(jsonPath("$.locationConfirmedAt").value(nullValue()))
                .andReturn().getResponse().getContentAsString();

        update(customer, JsonPath.read(body, "$.externalId"), LEGACY).andExpect(status().isOk());
    }

    @Test
    void aConfirmedPointIsStoredAndReadBack_andALegacyUpdateKeepsIt() throws Exception {
        String customer = registerCustomer();
        String body = save(customer, LOCATED).andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitude").value(-38.005544))
                .andExpect(jsonPath("$.countryCode").value("AR"))
                .andExpect(jsonPath("$.locationConfirmedAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.externalId");

        AddressEntity stored = addresses.findByExternalId(UUID.fromString(id)).orElseThrow();
        assertThat(stored.getLatitude()).isEqualByComparingTo("-38.005544");
        assertThat(stored.getLongitude()).isEqualByComparingTo("-57.5426");
        LocalDateTime confirmedAt = stored.getLocationConfirmedAt();
        assertThat(confirmedAt).isNotNull();

        update(customer, id, LEGACY).andExpect(status().isOk()).andExpect(jsonPath("$.province").value("Buenos Aires"));
        assertThat(addresses.findByExternalId(UUID.fromString(id)).orElseThrow().getLocationConfirmedAt())
                .isEqualTo(confirmedAt);

        update(customer, id, LEGACY.replace("1234", "1300")).andExpect(status().isOk())
                .andExpect(jsonPath("$.latitude").value(nullValue()))
                .andExpect(jsonPath("$.locationConfirmedAt").value(nullValue()));
    }

    @Test
    void theClientCannotChooseTheConfirmationDate() throws Exception {
        String body = save(registerCustomer(), LOCATED.replace("\"locationConfirmed\": true",
                "\"locationConfirmed\": true, \"locationConfirmedAt\": \"2000-01-01T00:00:00\""))
                .andReturn().getResponse().getContentAsString();

        String confirmedAt = JsonPath.read(body, "$.locationConfirmedAt");
        assertThat(confirmedAt).isNotNull().doesNotStartWith("2000");
    }

    @Test
    void invalidLocationsAreRejectedAndNothingIsStored() throws Exception {
        String customer = registerCustomer();
        long before = addresses.count();

        save(customer, LOCATED.replace(", \"locationConfirmed\": true", "")).andExpect(status().isBadRequest());
        save(customer, LOCATED.replace("\"longitude\": -57.5426,", "")).andExpect(status().isBadRequest());
        save(customer, LOCATED.replace("-38.00554449", "-91")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.latitude").isNotEmpty());
        save(customer, LOCATED.replace("\"AR\"", "\"ARG\"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.countryCode").isNotEmpty());
        save(customer, LOCATED.replace("-57.5426", "\"oeste\"")).andExpect(status().isBadRequest());
        save(customer, LEGACY.replace("San Martín", "a".repeat(256))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.street").isNotEmpty());

        assertThat(addresses.count()).isEqualTo(before);
    }

    /** Regresion: un exponente extremo pasaba el control de rango y fallaba al redondear (error 500). */
    @Test
    void coordinatesWithExtremeExponentsAreABadRequest() throws Exception {
        String customer = registerCustomer();
        long before = addresses.count();

        for (String extreme : new String[]{"1e-999999999", "-1e-999999999", "1e-10000000", "1e999999999"}) {
            save(customer, LOCATED.replace("-38.00554449", extreme)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.latitude").isNotEmpty());
            save(customer, LOCATED.replace("-57.5426", extreme)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.longitude").isNotEmpty());
        }
        assertThat(addresses.count()).isEqualTo(before);

        // Los valores normales con muchos decimales o en notacion cientifica corta siguen siendo validos.
        save(customer, LOCATED.replace("-38.00554449", "-38.005544499999999987").replace("-57.5426", "-5.75426E1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitude").value(-38.005544))
                .andExpect(jsonPath("$.longitude").value(-57.5426));
    }

    @Test
    void anotherCustomerCannotMoveMyPoint() throws Exception {
        String owner = registerCustomer();
        String id = idOf(save(owner, LOCATED));

        update(registerCustomer(), id, LOCATED.replace("-57.5426", "-60")).andExpect(status().isForbidden());

        assertThat(addresses.findByExternalId(UUID.fromString(id)).orElseThrow().getLongitude())
                .isEqualByComparingTo("-57.5426");
    }

    @Test
    void anAddressFromBeforeTheNewColumnsCanBeReadAndEdited() throws Exception {
        String email = "previa-" + shortId() + "@test.com";
        registerCustomer(email);
        String token = login(email, PASSWORD);
        AddressEntity old = transaction().execute(tx -> addresses.save(AddressEntity.builder()
                .street("Calle Vieja").streetNumber("1").city("Rosario").zipCode("2000").active(true)
                .user(userRepository.findByEmail(email).orElseThrow()).build()));

        mockMvc.perform(get("/api/addresses/{id}", old.getExternalId()).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.street").value("Calle Vieja"))
                .andExpect(jsonPath("$.latitude").value(nullValue()));

        update(token, old.getExternalId().toString(), LEGACY).andExpect(status().isOk());
    }

    // ------------------------------------------------------------- pedidos

    @Test
    void aDeliveryOrderCopiesTheLocation_andLaterEditsDoNotChangeIt() throws Exception {
        String customer = registerCustomer();
        String addressId = idOf(save(customer, LOCATED));

        String order = JsonPath.read(checkout(customer, "DELIVERY", addressId), "$.externalId");

        update(customer, addressId, LEGACY.replace("1234", "999")).andExpect(status().isOk());

        for (var request : new String[][]{{"/api/orders/" + order, customer}, {"/api/orders/admin/" + order, adminToken()}}) {
            mockMvc.perform(get(request[0]).header(HttpHeaders.AUTHORIZATION, bearer(request[1])))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.deliveryStreetNumber").value("1234"))
                    .andExpect(jsonPath("$.deliveryProvince").value("Buenos Aires"))
                    .andExpect(jsonPath("$.deliveryCountryCode").value("AR"))
                    .andExpect(jsonPath("$.deliveryLatitude").value(-38.005544))
                    .andExpect(jsonPath("$.deliveryLongitude").value(-57.5426));
        }
    }

    @Test
    void anOrderWithoutLocationOrWithPickupHasNoCoordinates() throws Exception {
        String customer = registerCustomer();
        String legacyOrder = checkout(customer, "DELIVERY", idOf(save(customer, LEGACY)));
        String pickup = checkout(registerCustomer(), "PICKUP", null);

        for (String body : new String[]{legacyOrder, pickup}) {
            assertThat(JsonPath.<Object>read(body, "$.deliveryLatitude")).isNull();
            assertThat(JsonPath.<Object>read(body, "$.deliveryLongitude")).isNull();
            assertThat(JsonPath.<Object>read(body, "$.deliveryProvince")).isNull();
        }
        assertThat(JsonPath.<String>read(legacyOrder, "$.deliveryStreet")).isEqualTo("San Martín");
    }

    @Test
    void anOrderFromBeforeTheNewColumnsCanStillBeRead() throws Exception {
        String email = "historico-" + shortId() + "@test.com";
        registerCustomer(email);
        UserEntity user = userRepository.findByEmail(email).orElseThrow();
        OrderEntity old = transaction().execute(tx -> orders.save(OrderEntity.builder()
                .user(user).status(OrderStatus.PAID).total(new BigDecimal("10.00")).createdAt(LocalDateTime.now())
                .deliveryType(DeliveryType.DELIVERY).deliveryStreet("Calle Vieja").deliveryStreetNumber("1")
                .deliveryCity("Rosario").deliveryZipCode("2000").items(new ArrayList<>()).build()));

        mockMvc.perform(get("/api/orders/{id}", old.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(login(email, PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryStreet").value("Calle Vieja"))
                .andExpect(jsonPath("$.deliveryLatitude").value(nullValue()))
                .andExpect(jsonPath("$.deliveryProvince").value(nullValue()));
    }

    // ------------------------------------------------------------- helpers

    private ResultActions save(String token, String json) throws Exception {
        return mockMvc.perform(post("/api/addresses").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions update(String token, String id, String json) throws Exception {
        return mockMvc.perform(put("/api/addresses/{id}", id).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.externalId");
    }

    private String checkout(String token, String deliveryType, String addressId) throws Exception {
        ProductVariantEntity variant = createVariant(3);
        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"))
                .andExpect(status().isOk());

        var request = post("/api/carts/checkout").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", UUID.randomUUID().toString()).param("deliveryType", deliveryType);
        if (addressId != null) {
            request.param("addressId", addressId);
        }

        return mockMvc.perform(request).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
    }
}
