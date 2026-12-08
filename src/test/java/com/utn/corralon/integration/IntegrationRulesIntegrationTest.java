package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.product.entity.ProductEntity;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 5: alta atomica de producto (INT-03), manejo global de errores
 * (VAL-03) y vencimiento en el listado de pedidos (ORD-03).
 */
class IntegrationRulesIntegrationTest extends AbstractHttpIntegrationTest {

    // ------------------------------------------------------------- INT-03

    @Test
    void productWithVariants_isCreatedAsAWhole() throws Exception {
        String admin = adminToken();
        String name = "Atomico " + shortId();

        String body = createWithVariants(admin, name, """
                {"attribute": "750 ml", "price": 100.00, "stock": 5, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null},
                {"attribute": "1500 ml", "price": 180.00, "stock": 0, "initialCost": 60.00, "wholesalePrice": 150.00, "wholesaleMinQty": 6}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(name))
                .andReturn().getResponse().getContentAsString();

        String productId = JsonPath.read(body, "$.externalId");

        mockMvc.perform(get("/api/catalog/products/{id}/variants", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void productWithVariants_createsNothingWhenOneVariantCannotBeCreated() throws Exception {
        String admin = adminToken();
        String name = "Atomico " + shortId();

        // La segunda variante repite el atributo: falla despues de crear el
        // producto y la primera variante.
        createWithVariants(admin, name, """
                {"attribute": "750 ml", "price": 100.00, "stock": 5, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null},
                {"attribute": "750 ml", "price": 120.00, "stock": 3, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null}
                """)
                .andExpect(status().isConflict());

        assertThat(productsNamed(name)).isZero();

        // Datos invalidos en una variante: tampoco queda nada.
        createWithVariants(admin, name, """
                {"attribute": "750 ml", "price": 100.00, "stock": 5, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null},
                {"attribute": "1500 ml", "price": -1, "stock": 3, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null}
                """)
                .andExpect(status().isBadRequest());

        createWithVariants(admin, name, "").andExpect(status().isBadRequest());

        assertThat(productsNamed(name)).isZero();

        // Corregido el problema, el mismo alta se puede reintentar tal cual.
        createWithVariants(admin, name, """
                {"attribute": "750 ml", "price": 100.00, "stock": 5, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null},
                {"attribute": "1500 ml", "price": 120.00, "stock": 3, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null}
                """)
                .andExpect(status().isCreated());

        assertThat(productsNamed(name)).isEqualTo(1);
    }

    @Test
    void productWithVariants_requiresPermission() throws Exception {
        String customer = registerCustomer();

        createWithVariants(customer, "Sin permiso", """
                {"attribute": "750 ml", "price": 100.00, "stock": 5, "initialCost": 60.00, "wholesalePrice": null, "wholesaleMinQty": null}
                """)
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------- VAL-03

    @Test
    void invalidRequests_areAnsweredWithTheRightCode_notWith500() throws Exception {
        String customer = registerCustomer();
        String admin = adminToken();

        // JSON mal formado.
        mockMvc.perform(post("/api/carts/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{esto no es json"))
                .andExpect(status().isBadRequest());

        // Identificador con formato invalido.
        mockMvc.perform(get("/api/orders/{id}", "no-es-un-uuid")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isBadRequest());

        // Encabezado obligatorio faltante.
        mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isBadRequest());

        // Parametro obligatorio faltante y valor de enumeracion inexistente.
        mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "TELETRANSPORTE"))
                .andExpect(status().isBadRequest());

        // Rol que no se puede asignar al crear un usuario: antes era un 500.
        mockMvc.perform(post("/api/users")
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Ana", "lastName": "Lopez", "email": "rol-%s@test.com",
                                 "password": "clave12345", "birthDate": "1990-05-20", "role": "ROLE_CUSTOMER"}
                                """.formatted(shortId())))
                .andExpect(status().isBadRequest());

        // Metodo no permitido en una ruta existente.
        mockMvc.perform(delete("/api/auth/login")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void securityErrors_keepTheirOwnCodes() throws Exception {
        String customer = registerCustomer();

        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login")
                        .with(request -> {
                            request.setRemoteAddr("198.51.100.201");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("nadie-" + shortId() + "@test.com", "clave-incorrecta")))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------- ORD-03

    @Test
    void myOrders_includeUntilWhenAPendingOrderCanBePaid() throws Exception {
        String customer = registerCustomer();
        ProductVariantEntity variant = createVariant(5);

        mockMvc.perform(post("/api/carts/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/orders/user").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].status").value("PENDING_PAYMENT"))
                .andExpect(jsonPath("$.content[0].expiresAt").isNotEmpty());
    }

    // ------------------------------------------------------------- helpers

    private ResultActions createWithVariants(String token, String name, String variantsJson) throws Exception {
        ProductEntity reference = productOf(createVariant(1));

        return mockMvc.perform(post("/api/products/with-variants")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "product": {
                            "name": "%s",
                            "description": null,
                            "supplierId": "%s",
                            "categoryId": "%s",
                            "brandId": "%s"
                          },
                          "variants": [%s]
                        }
                        """.formatted(name,
                        reference.getSupplier().getExternalId(),
                        reference.getCategory().getExternalId(),
                        reference.getBrand().getExternalId(),
                        variantsJson)));
    }

    private long productsNamed(String name) {
        return transaction().execute(status ->
                productRepository.findAll().stream().filter(product -> name.equals(product.getName())).count());
    }
}
