package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Listados paginados: ordenes, usuarios y movimientos de stock. */
class PaginationIntegrationTest extends AbstractHttpIntegrationTest {

    @Test
    void myOrders_arePagedNewestFirst_andTheClientCannotChangeTheOrder() throws Exception {
        String email = "paginas-" + shortId() + "@test.com";
        String token = registerCustomer(email);
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(20);
        List<String> newestFirst = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            newestFirst.add(0, createCancelledOrder(token, variant));
        }

        String first = body(token, "/api/orders/user?size=2");
        String middle = body(token, "/api/orders/user?size=2&page=1");
        String last = body(token, "/api/orders/user?size=2&page=2&sort=total,asc");

        assertPage(first, 0, 2, 5, 3);
        assertThat(ids(first)).containsExactlyElementsOf(newestFirst.subList(0, 2));
        assertThat(ids(middle)).containsExactlyElementsOf(newestFirst.subList(2, 4));
        assertThat(ids(last)).containsExactlyElementsOf(newestFirst.subList(4, 5));
        assertThat(ids(body(token, "/api/orders/user?size=2&page=9"))).isEmpty();
        // Un orden desconocido se ignora (no es un error) y el tamano tiene tope.
        assertPage(body(token, "/api/orders/user?size=5000&sort=nada"), 0, 100, 5, 1);

        // La vista de gestion del mismo cliente pagina igual.
        String userId = userRepository.findByEmail(email).orElseThrow().getExternalId().toString();
        String byUser = body(admin, "/api/orders/admin/user/" + userId + "?size=2&page=1");
        assertThat(ids(byUser)).containsExactlyElementsOf(newestFirst.subList(2, 4));
        assertThat(ids(body(admin, "/api/orders/admin?size=5"))).containsExactlyElementsOf(newestFirst);
    }

    @Test
    void aCustomerWithoutOrders_getsAnEmptyPage_andCannotListEveryOrder() throws Exception {
        String token = registerCustomer();

        assertPage(body(token, "/api/orders/user"), 0, 20, 0, 0);
        mockMvc.perform(get("/api/orders/admin").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/orders/user")).andExpect(status().isUnauthorized());
    }

    @Test
    void users_areFilteredByRoleBeforePaging() throws Exception {
        String admin = adminToken();
        registerCustomer();
        registerCustomer();
        registerCustomer();

        String firstPage = body(admin, "/api/users?role=ROLE_CUSTOMER&size=2");
        List<List<String>> roles = JsonPath.read(firstPage, "$.content[*].roles");

        assertThat(roles).hasSize(2).allMatch(value -> value.contains("ROLE_CUSTOMER"));
        int customers = JsonPath.read(firstPage, "$.page.totalElements");
        int everyone = JsonPath.read(body(admin, "/api/users?size=1"), "$.page.totalElements");
        assertThat(customers).isGreaterThanOrEqualTo(3).isLessThan(everyone);
        assertThat(allUsers(admin, "/api/users?role=ROLE_CUSTOMER")).hasSize(customers);
        assertThat(JsonPath.<List<List<String>>>read(body(admin, "/api/users/inactive?role=ROLE_ADMIN"),
                "$.content[*].roles")).allMatch(value -> value.contains("ROLE_ADMIN"));

        mockMvc.perform(get("/api/users?role=ROLE_NADA").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().is4xxClientError());
        mockMvc.perform(get("/api/users?role=ROLE_CUSTOMER")
                        .header(HttpHeaders.AUTHORIZATION, bearer(registerCustomer())))
                .andExpect(status().isForbidden());
    }

    @Test
    void stockMovements_arePagedNewestFirst() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(20);
        String token = registerCustomer();
        createCancelledOrder(token, variant);
        createCancelledOrder(token, variant);
        String url = "/api/stock-movements/variant/" + variant.getExternalId();

        String all = body(admin, url);
        int total = JsonPath.read(all, "$.page.totalElements");
        String last = body(admin, url + "?size=3&page=1");

        assertThat(total).isEqualTo(4);
        assertThat(JsonPath.<List<String>>read(all, "$.content[*].type"))
                .containsExactly("CANCELLATION", "SALE", "CANCELLATION", "SALE");
        assertPage(last, 1, 3, 4, 2);
        assertThat(JsonPath.<List<String>>read(last, "$.content[*].type")).containsExactly("SALE");
    }

    // ------------------------------------------------------------- ayudas

    private String createCancelledOrder(String token, ProductVariantEntity variant) throws Exception {
        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"))
                .andExpect(status().isOk());
        String order = mockMvc.perform(post("/api/carts/checkout").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(order, "$.externalId");
        mockMvc.perform(post("/api/orders/{id}/cancel", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNoContent());
        return id;
    }

    private String body(String token, String url) throws Exception {
        return mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static List<String> ids(String body) {
        return JsonPath.read(body, "$.content[*].externalId");
    }

    private static void assertPage(String body, int number, int size, int totalElements, int totalPages) {
        assertThat(JsonPath.<Integer>read(body, "$.page.number")).isEqualTo(number);
        assertThat(JsonPath.<Integer>read(body, "$.page.size")).isEqualTo(size);
        assertThat(JsonPath.<Integer>read(body, "$.page.totalElements")).isEqualTo(totalElements);
        assertThat(JsonPath.<Integer>read(body, "$.page.totalPages")).isEqualTo(totalPages);
    }
}
