package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Busqueda, orden, fechas y paginacion de la gestion de pedidos, contra MySQL real (aislado). */
class OrderListingIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private UserRepository users;

    private record Fixture(String admin, String customerId, List<String> ids) {
    }

    /**
     * Tres pedidos de un cliente con apellido unico: importes 300, 100 y 200, creados el 10/03/2019 a las 00:00,
     * el 10/03/2019 a las 23:59:59 y el 11/03/2019 a las 00:00.
     */
    private Fixture fixture(String lastName) throws Exception {
        String email = "listado-" + shortId() + "@test.com";
        String token = registerCustomer(email);
        var user = users.findByEmail(email).orElseThrow();
        transaction().executeWithoutResult(s -> {
            var managed = users.findById(user.getId()).orElseThrow();
            managed.setName("Mar\u00eda Jos\u00e9");
            managed.setLastName(lastName);
        });

        ProductVariantEntity variant = createVariant(20);
        String[] totals = {"300.00", "100.00", "200.00"};
        LocalDateTime[] dates = {
                LocalDateTime.of(2019, 3, 10, 0, 0),
                LocalDateTime.of(2019, 3, 10, 23, 59, 59),
                LocalDateTime.of(2019, 3, 11, 0, 0)};
        List<String> ids = new ArrayList<>();

        for (int i = 0; i < 3; i++) {
            String id = cancelledOrder(token, variant);
            ids.add(id);
            int index = i;
            transaction().executeWithoutResult(s -> {
                OrderEntity order = orderRepository.findByExternalId(UUID.fromString(id)).orElseThrow();
                order.setTotal(new BigDecimal(totals[index]));
                order.setItemsOriginalTotal(new BigDecimal(totals[index]));
                order.setPromotionsDiscountTotal(BigDecimal.ZERO);
                // createdAt no se actualiza desde la entidad en todos los casos: se confirma abajo.
                order.setCreatedAt(dates[index]);
            });
        }

        return new Fixture(adminToken(), user.getExternalId().toString(), ids);
    }

    @Test
    void searchesByPartOfNameAndLastName_ignoringCaseAndAccents() throws Exception {
        String lastName = "Fern\u00e1ndez" + letters();
        Fixture f = fixture(lastName);
        String tail = lastName.substring("Fern\u00e1ndez".length());

        for (String term : List.of(tail, "fernandez" + tail, "MARIA fernandez" + tail,
                "jos " + tail.toLowerCase(), "andez" + tail + " mar")) {
            assertThat(listed(f.admin(), "search", term)).as(term).containsExactlyInAnyOrderElementsOf(f.ids());
        }
        assertThat(listed(f.admin(), "search", "pedro " + tail)).isEmpty();
        assertThat(listed(f.admin(), "search", "%" + tail)).isEmpty();
        assertThat(listed(f.admin(), "search", "nadie-con-este-nombre")).isEmpty();
    }

    @Test
    void searchesByPartOfTheOrderNumber() throws Exception {
        Fixture f = fixture("Numero" + letters());
        String id = f.ids().get(1);
        String number = id.substring(0, 8);

        assertThat(listed(f.admin(), "search", "#" + number.toUpperCase())).containsExactly(id);
        assertThat(listed(f.admin(), "search", "#" + number.substring(1, 7))).contains(id);
        assertThat(listed(f.admin(), "search", id)).containsExactly(id);
        assertThat(listed(f.admin(), "search", "#zzzz")).isEmpty();
    }

    @Test
    void sortsByDateAndByTotal_acrossPages() throws Exception {
        String lastName = "Orden" + letters();
        Fixture f = fixture(lastName);
        String first = f.ids().get(0);
        String second = f.ids().get(1);
        String third = f.ids().get(2);

        assertThat(listed(f.admin(), "search", lastName)).containsExactly(third, second, first);
        assertThat(listed(f.admin(), "search", lastName, "order", "newest")).containsExactly(third, second, first);
        assertThat(listed(f.admin(), "search", lastName, "order", "oldest")).containsExactly(first, second, third);
        assertThat(listed(f.admin(), "search", lastName, "order", "total_desc")).containsExactly(first, third, second);
        assertThat(listed(f.admin(), "search", lastName, "order", "total_asc")).containsExactly(second, third, first);
        assertThat(listed(f.admin(), "search", lastName, "order", "cualquiera")).containsExactly(third, second, first);

        String page = response(f.admin(), "/api/orders/admin", "search", lastName, "order", "total_asc",
                "size", "2", "page", "1");
        assertThat(JsonPath.<List<String>>read(page, "$.content[*].externalId")).containsExactly(first);
        assertThat(JsonPath.<Integer>read(page, "$.page.totalElements")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(page, "$.page.totalPages")).isEqualTo(2);
    }

    @Test
    void filtersByWholeDays_andCombinesWithTheCustomerListing() throws Exception {
        String lastName = "Fecha" + letters();
        Fixture f = fixture(lastName);
        String first = f.ids().get(0);
        String second = f.ids().get(1);
        String third = f.ids().get(2);

        assertThat(listed(f.admin(), "search", lastName, "from", "2019-03-10", "to", "2019-03-10"))
                .containsExactly(second, first);
        assertThat(listed(f.admin(), "search", lastName, "from", "2019-03-11", "to", "2019-03-11"))
                .containsExactly(third);
        assertThat(listed(f.admin(), "search", lastName, "from", "2019-03-10", "to", "2019-03-11")).hasSize(3);
        assertThat(listed(f.admin(), "search", lastName, "from", "2019-03-11")).containsExactly(third);
        assertThat(listed(f.admin(), "search", lastName, "to", "2019-03-09")).isEmpty();

        String byUser = response(f.admin(), "/api/orders/admin/user/" + f.customerId(),
                "from", "2019-03-10", "to", "2019-03-10", "order", "total_asc");
        assertThat(JsonPath.<List<String>>read(byUser, "$.content[*].externalId")).containsExactly(second, first);
    }

    @Test
    void invalidFiltersAreRejected_andOnlyStaffCanList() throws Exception {
        String admin = adminToken();
        String customer = registerCustomer();

        for (String query : List.of("from=2019-03-11&to=2019-03-10", "from=ayer", "search=" + "a".repeat(101))) {
            mockMvc.perform(get("/api/orders/admin?" + query).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                    .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/api/orders/admin?search=a").header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/orders/admin?search=a").header(HttpHeaders.AUTHORIZATION, bearer(employeeToken())))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------- ayudas

    /** Letras (sin digitos) para que un apellido de prueba no se confunda con otro. */
    private String letters() {
        StringBuilder text = new StringBuilder();
        UUID.randomUUID().toString().replace("-", "").substring(0, 10).chars()
                .forEach(c -> text.append((char) ('g' + Character.digit(c, 16))));
        return text.toString();
    }

    private String cancelledOrder(String token, ProductVariantEntity variant) throws Exception {
        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 1}"))
                .andExpect(status().isOk());
        String id = JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.externalId");
        mockMvc.perform(post("/api/orders/{id}/cancel", id).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNoContent());
        return id;
    }

    private String employeeToken() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";
        userService.create(UserRequestDTO.builder().birthDate(LocalDate.now().minusYears(30))
                .email(email).name("Empleado").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());
        return login(email, PASSWORD);
    }

    private List<String> listed(String token, String... params) throws Exception {
        return JsonPath.read(response(token, "/api/orders/admin", params), "$.content[*].externalId");
    }

    private String response(String token, String url, String... params) throws Exception {
        var request = get(url).header(HttpHeaders.AUTHORIZATION, bearer(token));
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
