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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pais y ubicacion obligatorios por HTTP, direcciones anteriores y copia en los pedidos, con MySQL real. */
class AddressLocationIntegrationTest extends AbstractHttpIntegrationTest {

    /** Solo el domicilio escrito, sin pais ni punto. */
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
    void addressesWithoutPointConfirmationOrFromAnotherCountryAreNotCreated() throws Exception {
        String customer = registerCustomer();
        long before = addresses.count();

        save(customer, LEGACY).andExpect(status().isBadRequest());
        save(customer, LOCATED.replace("\"latitude\": -38.00554449, \"longitude\": -57.5426, \"locationConfirmed\": true",
                "\"locationConfirmed\": false")).andExpect(status().isBadRequest());
        save(customer, LOCATED.replace("\"countryCode\": \"AR\",", "")).andExpect(status().isBadRequest());
        for (String country : new String[]{"BO", "uy"}) {
            save(customer, LOCATED.replace("\"AR\"", "\"" + country + "\"")).andExpect(status().isBadRequest())
                    .andExpect(content().string("Solo realizamos envíos dentro de Argentina."));
        }
        // Declarar AR no alcanza: Montevideo y La Paz.
        for (String[] point : new String[][]{{"-34.9011", "-56.1645"}, {"-16.4897", "-68.1193"}}) {
            save(customer, LOCATED.replace("-38.00554449", point[0]).replace("-57.5426", point[1]))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("fuera de Argentina")));
        }
        assertThat(addresses.count()).isEqualTo(before);

        save(customer, LOCATED.replace("\"AR\"", "\"ar\"")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.countryCode").value("AR"));
    }

    @Test
    void editingFloorKeepsThePoint_butChangingTheStreetNumberNeedsANewOne() throws Exception {
        String customer = registerCustomer();
        String body = save(customer, LOCATED).andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitude").value(-38.005544))
                .andExpect(jsonPath("$.countryCode").value("AR"))
                .andExpect(jsonPath("$.locationConfirmedAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.externalId");

        AddressEntity stored = addresses.findByExternalId(UUID.fromString(id)).orElseThrow();
        assertThat(stored.getLongitude()).isEqualByComparingTo("-57.5426");
        LocalDateTime confirmedAt = stored.getLocationConfirmedAt();
        assertThat(confirmedAt).isNotNull();

        update(customer, id, LEGACY.replace("\"floor\": null", "\"floor\": \"4\"")).andExpect(status().isOk())
                .andExpect(jsonPath("$.floor").value("4"));
        assertThat(addresses.findByExternalId(UUID.fromString(id)).orElseThrow().getLocationConfirmedAt())
                .isEqualTo(confirmedAt);

        update(customer, id, LEGACY.replace("1234", "1300")).andExpect(status().isBadRequest());
        AddressEntity untouched = addresses.findByExternalId(UUID.fromString(id)).orElseThrow();
        assertThat(untouched.getStreetNumber()).isEqualTo("1234");
        assertThat(untouched.getLocationConfirmedAt()).isEqualTo(confirmedAt);

        update(customer, id, LOCATED.replace("1234", "1300")).andExpect(status().isOk())
                .andExpect(jsonPath("$.streetNumber").value("1300"));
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
        save(customer, LOCATED.replace("San Martín", "a".repeat(256))).andExpect(status().isBadRequest())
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
    void anAddressFromBeforeTheRulesCanBeRead_butNeedsAPointToBeSaved() throws Exception {
        String email = "previa-" + shortId() + "@test.com";
        registerCustomer(email);
        String token = login(email, PASSWORD);
        AddressEntity old = oldAddress(email);

        mockMvc.perform(get("/api/addresses/{id}", old.getExternalId()).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.street").value("Calle Vieja"))
                .andExpect(jsonPath("$.latitude").value(nullValue()));

        update(token, old.getExternalId().toString(), LEGACY).andExpect(status().isBadRequest());
        assertThat(addresses.findByExternalId(old.getExternalId()).orElseThrow().getStreet()).isEqualTo("Calle Vieja");

        update(token, old.getExternalId().toString(), LOCATED).andExpect(status().isOk())
                .andExpect(jsonPath("$.countryCode").value("AR"));
    }

    // ------------------------------------------------------------- pedidos

    @Test
    void aDeliveryOrderCopiesTheLocation_andLaterEditsDoNotChangeIt() throws Exception {
        String customer = registerCustomer();
        String addressId = idOf(save(customer, LOCATED));

        String order = JsonPath.read(checkout(customer, "DELIVERY", addressId), "$.externalId");

        update(customer, addressId, LOCATED.replace("1234", "999")).andExpect(status().isOk());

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
    void aDeliveryOrderToAnIncompleteOrForeignAddressIsRejected() throws Exception {
        String email = "envio-" + shortId() + "@test.com";
        registerCustomer(email);
        String token = login(email, PASSWORD);
        AddressEntity old = oldAddress(email);
        AddressEntity foreign = oldAddress(email);
        transaction().executeWithoutResult(tx -> {
            AddressEntity address = addresses.findByExternalId(foreign.getExternalId()).orElseThrow();
            address.setCountryCode("BO");
            address.setLatitude(new BigDecimal("-16.5"));
            address.setLongitude(new BigDecimal("-68.1"));
            address.setLocationConfirmedAt(LocalDateTime.now());
        });
        ProductVariantEntity variant = createVariant(3);
        addToCart(token, variant);
        long before = orders.count();

        for (AddressEntity address : new AddressEntity[]{old, foreign}) {
            mockMvc.perform(post("/api/carts/checkout").header(HttpHeaders.AUTHORIZATION, bearer(token))
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .param("deliveryType", "DELIVERY").param("addressId", address.getExternalId().toString()))
                    .andExpect(status().is4xxClientError())
                    .andExpect(content().string(org.hamcrest.Matchers.containsString("ubicación confirmada")));
        }

        assertThat(orders.count()).isEqualTo(before);
    }

    @Test
    void aPickupOrderNeedsNoAddress() throws Exception {
        String pickup = checkout(registerCustomer(), "PICKUP", null);

        assertThat(JsonPath.<Object>read(pickup, "$.deliveryLatitude")).isNull();
        assertThat(JsonPath.<Object>read(pickup, "$.deliveryCountryCode")).isNull();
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

    /** Como las guardadas antes de las reglas: sin pais ni punto. */
    private AddressEntity oldAddress(String email) {
        return transaction().execute(tx -> addresses.save(AddressEntity.builder()
                .street("Calle Vieja").streetNumber("1").city("Rosario").zipCode("2000").active(true)
                .user(userRepository.findByEmail(email).orElseThrow()).build()));
    }

    private void addToCart(String token, ProductVariantEntity variant) throws Exception {
        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"))
                .andExpect(status().isOk());
    }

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
        addToCart(token, createVariant(3));

        var request = post("/api/carts/checkout").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", UUID.randomUUID().toString()).param("deliveryType", deliveryType);
        if (addressId != null) {
            request.param("addressId", addressId);
        }

        return mockMvc.perform(request).andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
    }
}
