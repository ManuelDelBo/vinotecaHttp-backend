package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 2 de punta a punta: cantidades (QTY-01), items no disponibles
 * (CAR-01, CAR-02, CAR-03), sesion desde el registro (AUT-01) y pagos
 * aprobados por defecto (PAG-01).
 */
class CartFlowIntegrationTest extends AbstractHttpIntegrationTest {

    @Test
    void disabledVariantInTheCart_doesNotBlockAddingOthers_butBlocksCheckoutUntilRemoved() throws Exception {
        // El token es el que devuelve el registro: no hace falta iniciar sesion aparte.
        String token = registerCustomer();
        ProductVariantEntity disabled = createVariant(5);
        ProductVariantEntity active = createVariant(5);

        addItem(token, disabled, 1).andExpect(status().isOk());

        setVariantActive(disabled, false);

        // El carrito identifica el item no disponible y no lo cuenta en el total.
        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchasable").value(false))
                .andExpect(jsonPath("$.totalAmount").value(0))
                .andExpect(jsonPath("$.cartItems[0].available").value(false))
                .andExpect(jsonPath("$.cartItems[0].availability").value("VARIANT_INACTIVE"))
                .andExpect(jsonPath("$.cartItems[0].availableStock").value(0));

        // CAR-02: el item deshabilitado no impide agregar otra variante.
        addItem(token, active, 2)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cartItems", hasSize(2)))
                .andExpect(jsonPath("$.purchasable").value(false))
                .andExpect(jsonPath("$.totalAmount").value(200.00));

        // No se puede cambiar la cantidad del item no disponible...
        mockMvc.perform(patch("/api/carts/items/{id}", disabled.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 2}"))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("disponible para la venta")));

        // ...ni finalizar la compra mientras siga en el carrito.
        checkout(token)
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("No se puede finalizar la compra")))
                .andExpect(content().string(containsString("disponible para la venta")));

        assertThat(currentStock(active)).isEqualTo(5);

        // Se puede quitar, y entonces el carrito vuelve a ser comprable.
        mockMvc.perform(delete("/api/carts/items/{id}", disabled.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cartItems", hasSize(1)))
                .andExpect(jsonPath("$.purchasable").value(true));

        String orderBody = checkout(token)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(currentStock(active)).isEqualTo(3);

        // Elegir el medio de pago no aprueba nada: hace falta la confirmacion.
        String orderId = JsonPath.read(orderBody, "$.externalId");

        mockMvc.perform(post("/api/payments/pay")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId": "%s", "paymentMethod": "TRANSFER"}
                                """.formatted(orderId)))
                .andExpect(status().is2xxSuccessful())
                .andExpect(jsonPath("$.status").value("PENDING"));

        confirmPayment(orderId);

        mockMvc.perform(get("/api/orders/{id}", orderId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"));

        // El stock vendido no se devuelve.
        assertThat(currentStock(active)).isEqualTo(3);
    }

    @Test
    void invalidQuantities_areRejectedAndNeverTurnedIntoAnotherValue() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);

        for (String invalid : new String[]{"-3", "0", "null", "2.5", "\"3\""}) {
            addItemRaw(token, variant.getExternalId(), invalid).andExpect(status().isBadRequest());
        }

        // Nada se agrego: ni siquiera existe el carrito.
        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());

        addItem(token, variant, 2).andExpect(status().isOk());

        for (String invalid : new String[]{"-3", "0", "2.5"}) {
            mockMvc.perform(patch("/api/carts/items/{id}", variant.getExternalId())
                            .header(HttpHeaders.AUTHORIZATION, bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"quantity\": " + invalid + "}"))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cartItems", hasSize(1)))
                .andExpect(jsonPath("$.cartItems[0].quantity").value(2));
    }

    @Test
    void stockProblems_areReportedWithProductAndQuantities_andCanBeFixedByLoweringTheQuantity() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);

        // Pedir mas de lo que hay: mensaje con cantidades, no un identificador.
        addItem(token, variant, 6)
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("la cantidad solicitada es 6 y quedan 5")));

        addItem(token, variant, 3).andExpect(status().isOk());

        // Sumar unidades cuenta lo que ya esta en el carrito.
        addItem(token, variant, 3)
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("la cantidad solicitada es 6 y quedan 5")));

        // Otra venta deja menos stock que lo cargado en el carrito.
        setVariantStock(variant, 2);

        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchasable").value(false))
                .andExpect(jsonPath("$.cartItems[0].availability").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.cartItems[0].availableStock").value(2));

        checkout(token)
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("la cantidad solicitada es 3 y quedan 2")));

        // Bajar la cantidad a lo disponible lo resuelve.
        mockMvc.perform(patch("/api/carts/items/{id}", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchasable").value(true));

        checkout(token).andExpect(status().isCreated());

        assertThat(currentStock(variant)).isZero();
    }

    @Test
    void registrationToken_identifiesTheNewCustomer() throws Exception {
        String email = "nueva.cuenta-" + shortId() + "@test.com";
        String token = registerCustomer(email);

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.roles", hasSize(1)))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_CUSTOMER"));

        // Es un token de cliente: no abre endpoints de gestion.
        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden());
    }

    @Test
    void staffCannotAddToACartNorCheckout() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";
        userService.create(com.utn.vinoteca.features.user.dto.UserRequestDTO.builder()
                .birthDate(java.time.LocalDate.now().minusYears(30)).email(email).name("Empleado").lastName("Test")
                .password(PASSWORD).role(com.utn.vinoteca.features.auth.Roles.ROLE_EMPLOYEE).build());

        for (String token : new String[]{adminToken(), login(email, PASSWORD)}) {
            addItemRaw(token, UUID.randomUUID(), "1").andExpect(status().isForbidden());
            checkout(token).andExpect(status().isForbidden());
        }
    }

    // ---------- helpers ----------

    private ResultActions addItem(String token, ProductVariantEntity variant, int quantity) throws Exception {
        return addItemRaw(token, variant.getExternalId(), String.valueOf(quantity));
    }

    private ResultActions addItemRaw(String token, UUID variantId, String quantity) throws Exception {
        return mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\": \"" + variantId + "\", \"quantity\": " + quantity + "}"));
    }

    private ResultActions checkout(String token) throws Exception {
        return mockMvc.perform(post("/api/carts/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .param("deliveryType", "PICKUP"));
    }

    private void setVariantActive(ProductVariantEntity variant, boolean active) {
        transaction().executeWithoutResult(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow().setActive(active));
    }

    private void setVariantStock(ProductVariantEntity variant, int stock) {
        transaction().executeWithoutResult(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow().setStock(stock));
    }
}
