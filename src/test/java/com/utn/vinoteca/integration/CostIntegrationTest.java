package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.auth.PermitEntity;
import com.utn.vinoteca.features.auth.Permits;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.auth.RolesRepository;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.cost.CostSource;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.stockMovement.entity.StockMovementEntity;
import com.utn.vinoteca.features.stockMovement.enums.StockMovementType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Costos de compra: carga inicial, ingresos, promedio ponderado, permisos y costo historico (API real y MySQL). */
class CostIntegrationTest extends AbstractPromotionIntegrationTest {

    @org.springframework.beans.factory.annotation.Autowired
    private RolesRepository rolesRepository;

    @Test
    void receipts_updateTheWeightedAverage_andStoreEachReception() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(10);

        // Con stock de costo desconocido no se puede promediar.
        receive(admin, variant, 10, "8000").andExpect(status().isConflict());
        assertThat(currentStock(variant)).isEqualTo(10);

        estimate(variant, "6500");
        receive(admin, variant, 10, "8000").andExpect(status().isOk())
                .andExpect(jsonPath("$.stock").value(20))
                .andExpect(jsonPath("$.previousAverageCost").value(6500.0))
                .andExpect(jsonPath("$.averageCost").value(7250.0));
        receive(admin, variant, 5, "9000").andExpect(status().isOk())
                .andExpect(jsonPath("$.averageCost").value(7600.0));

        UUID supplier = productOf(variant).getSupplier().getExternalId();
        mockMvc.perform(receiptRequest(admin, "{\"variantId\":\"" + variant.getExternalId()
                        + "\",\"quantity\":1,\"unitCost\":10,\"supplierId\":\"" + supplier
                        + "\",\"receivedOn\":\"" + today() + "\",\"note\":\"Factura 12\"}"))
                .andExpect(status().isOk());

        List<StockMovementEntity> movements = movementsOf(variant);
        assertThat(movements).hasSize(3).allSatisfy(movement -> {
            assertThat(movement.getType()).isEqualTo(StockMovementType.ENTRY);
            assertThat(movement.getReceivedOn()).isEqualTo(today());
            assertThat(movement.getCreatedByUserId()).isNotNull();
            assertThat(movement.getAverageCostAfter()).isNotNull();
        });
        assertThat(movements).anySatisfy(movement -> {
            assertThat(movement.getSupplierId()).isNotNull();
            assertThat(movement.getReason()).isEqualTo("Factura 12");
        });

        mockMvc.perform(receiptRequest(admin, "{\"variantId\":\"" + variant.getExternalId()
                        + "\",\"quantity\":1,\"unitCost\":10,\"receivedOn\":\"" + today().plusDays(1) + "\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void adjustments_neverChangeTheAverage_andKeepTheCostOfTheUnits() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(10);
        estimate(variant, "500");

        adjust(admin, variant, -4).andExpect(status().isOk());
        adjust(admin, variant, 2).andExpect(status().isOk());

        assertThat(reload(variant).getAverageCost()).isEqualByComparingTo("500");
        assertThat(movementsOf(variant)).hasSize(2).allSatisfy(movement -> {
            assertThat(movement.getUnitCost()).isEqualByComparingTo("500");
            assertThat(movement.getReceivedOn()).isNull();
        });

        // Sin costo conocido el ajuste se permite y el costo sigue desconocido.
        ProductVariantEntity unknown = createVariant(1);
        adjust(admin, unknown, 3).andExpect(status().isOk());
        assertThat(reload(unknown).getAverageCost()).isNull();
    }

    @Test
    void orderKeepsTheCostItLeftWith_andCancellationReturnsAtThatCost() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(10);
        estimate(variant, "100");
        String customer = registerCustomer();
        String order = order(customer, variant, 4);

        assertThat(itemCost(order)).isEqualByComparingTo("100");

        receive(admin, variant, 6, "200").andExpect(status().isOk()); // 6 x 100 + 6 x 200 = 150
        assertThat(itemCost(order)).isEqualByComparingTo("100");

        mockMvc.perform(post("/api/orders/{id}/cancel", order).header(HttpHeaders.AUTHORIZATION, bearer(customer)))
                .andExpect(status().is2xxSuccessful());

        // 12 x 150 + 4 x 100 = 137.5
        assertThat(reload(variant).getAverageCost()).isEqualByComparingTo("137.5");
        assertThat(currentStock(variant)).isEqualTo(16);
        assertThat(movementsOf(variant)).filteredOn(m -> m.getType() == StockMovementType.CANCELLATION)
                .singleElement().satisfies(m -> assertThat(m.getUnitCost()).isEqualByComparingTo("100"));
        assertThat(itemCost(order)).isEqualByComparingTo("100");

        String body = mockMvc.perform(get("/api/orders/{id}", order).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("unitCost", "Cost");
    }

    @Test
    void concurrentReceipts_areAllCountedInTheAverage() throws Exception {
        String admin = adminToken();
        ProductVariantEntity variant = createVariant(0);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<CompletableFuture<Integer>> calls = List.of("100", "200", "300", "400").stream()
                    .map(cost -> CompletableFuture.supplyAsync(() -> {
                        try {
                            start.await();
                            return receive(admin, variant, 10, cost).andReturn().getResponse().getStatus();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    }, pool))
                    .toList();
            start.countDown();

            for (CompletableFuture<Integer> call : calls) {
                assertThat(call.get(30, TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(currentStock(variant)).isEqualTo(40);
        assertThat(reload(variant).getAverageCost()).isEqualByComparingTo("250");
    }

    @Test
    void employeesOperateWithCosts_andCustomersAndGuestsCannot() throws Exception {
        String employee = employeeToken();
        String customer = registerCustomer();
        ProductVariantEntity variant = createVariant(10);

        estimate(variant, "100");
        receive(employee, variant, 10, "200").andExpect(status().isOk()).andExpect(jsonPath("$.averageCost").value(150.0));
        adjust(employee, variant, -2).andExpect(status().isOk());

        String history = mockMvc.perform(get("/api/costs/variants/{id}/history", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(employee)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cost.initialCost").value(100.0))
                .andExpect(jsonPath("$.cost.initialCostSource").value("ESTIMATED_INITIAL_COST"))
                .andExpect(jsonPath("$.cost.averageCost").value(150.0))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].kind").value("ADJUSTMENT"))
                .andExpect(jsonPath("$.entries[0].unitCost").doesNotExist())
                .andExpect(jsonPath("$.entries[1].kind").value("PURCHASE"))
                .andExpect(jsonPath("$.entries[1].unitCost").value(200.0))
                .andExpect(jsonPath("$.entries[1].userName").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        assertThat(history).doesNotContainIgnoringCase("profit").doesNotContainIgnoringCase("margin");

        for (String path : List.of("/api/costs/variants", "/api/costs/variants/" + variant.getExternalId() + "/history")) {
            mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(customer))).andExpect(status().isForbidden());
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
        receive(customer, variant, 1, "1").andExpect(status().isForbidden());

        String catalog = mockMvc.perform(get("/api/catalog/products")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(catalog).doesNotContainIgnoringCase("cost");
    }

    @Test
    void profitabilityPermission_belongsOnlyToAdministrators() throws Exception {
        assertThat(permitsOf(Roles.ROLE_ADMIN)).contains(Permits.COST_READ, Permits.PROFITABILITY_READ);
        assertThat(permitsOf(Roles.ROLE_EMPLOYEE)).contains(Permits.COST_READ, Permits.STOCK_ENTRY)
                .doesNotContain(Permits.PROFITABILITY_READ);
        assertThat(permitsOf(Roles.ROLE_CUSTOMER)).doesNotContain(Permits.COST_READ, Permits.PROFITABILITY_READ);
    }

    private List<Permits> permitsOf(Roles role) {
        return transaction().execute(status -> rolesRepository.findByRole(role).orElseThrow().getPermits().stream()
                .map(PermitEntity::getPermit).toList());
    }

    @Test
    void variantsCreatedAfterCosts_getNoEstimate_andKeepTheirInitialCost() throws Exception {
        String employee = employeeToken();
        UUID product = productOf(createVariant(0)).getExternalId();

        create(employee, product, "Sin costo", 0, null).andExpect(status().isConflict());
        create(employee, product, "Costo cero", 1, "0").andExpect(status().isBadRequest());
        String body = create(employee, product, "Del empleado", 8, "650").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContainIgnoringCase("cost");
        UUID id = UUID.fromString(JsonPath.read(body, "$.externalId"));
        ProductVariantEntity created = productVariantRepository.findByExternalId(id).orElseThrow();

        assertThat(movementsOf(created)).singleElement().satisfies(movement -> {
            assertThat(movement.getUnitCost()).isEqualByComparingTo("650");
            assertThat(movement.getCreatedByUserId()).isNotNull();
            assertThat(movement.getReceivedOn()).isNull();
        });

        receive(employee, created, 8, "850").andExpect(status().isOk()).andExpect(jsonPath("$.averageCost").value(750.0));
        // Editar precio (o mandar un costo en la edicion) no toca ningun costo.
        putJson(employee, "/api/product-variants/" + id, "{\"attribute\":\"Del empleado\",\"price\":2000,\"stock\":16,"
                + "\"initialCost\":1,\"productId\":\"" + product + "\"}").andExpect(status().isOk());
        assertThat(reload(created).getAverageCost()).isEqualByComparingTo("750");
        assertThat(reload(created).getInitialCost()).isEqualByComparingTo("650");
        assertThat(reload(created).getInitialCostSource()).isEqualTo(CostSource.DECLARED);

        mockMvc.perform(get("/api/costs/variants/{id}/history", id).header(HttpHeaders.AUTHORIZATION, bearer(employee)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.initialCostUserName").isNotEmpty())
                .andExpect(jsonPath("$.entries[0].kind").value("PURCHASE"))
                .andExpect(jsonPath("$.entries[1].kind").value("INITIAL_STOCK"));
    }

    // ------------------------------------------------------------- ayudas

    private static LocalDate today() {
        return LocalDate.now(AppTime.ARGENTINA);
    }

    /** Deja la variante como la deja la V11_05 con las que ya existian. */
    private void estimate(ProductVariantEntity variant, String cost) {
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity stored = productVariantRepository.findById(variant.getId()).orElseThrow();
            stored.setAverageCost(new BigDecimal(cost));
            stored.setCostSource(CostSource.ESTIMATED_INITIAL_COST);
            stored.setInitialCost(new BigDecimal(cost));
            stored.setInitialCostSource(CostSource.ESTIMATED_INITIAL_COST);
        });
    }

    private ResultActions receive(String token, ProductVariantEntity variant, int quantity, String cost) throws Exception {
        return mockMvc.perform(receiptRequest(token, "{\"variantId\":\"" + variant.getExternalId() + "\",\"quantity\":"
                + quantity + ",\"unitCost\":" + cost + ",\"receivedOn\":\"" + today() + "\"}"));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder receiptRequest(String token,
                                                                                                    String body) {
        return post("/api/product-variants/stock/entry")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(body);
    }

    private ResultActions adjust(String token, ProductVariantEntity variant, int quantity) throws Exception {
        return postJson(token, "/api/product-variants/stock/adjustment", "{\"variantId\":\"" + variant.getExternalId()
                + "\",\"quantity\":" + quantity + ",\"reason\":\"Conteo de deposito\"}");
    }

    private ResultActions create(String token, UUID product, String attribute, int stock, String cost) throws Exception {
        return postJson(token, "/api/product-variants", "{\"attribute\":\"" + attribute + "\",\"price\":1000,\"stock\":"
                + stock + (cost == null ? "" : ",\"initialCost\":" + cost) + ",\"productId\":\"" + product + "\"}");
    }

    private String order(String customer, ProductVariantEntity variant, int quantity) throws Exception {
        postJson(customer, "/api/carts/items",
                "{\"productVariantId\":\"" + variant.getExternalId() + "\",\"quantity\":" + quantity + "}")
                .andExpect(status().isOk());

        String body = mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContainIgnoringCase("cost");

        return JsonPath.read(body, "$.externalId");
    }

    private BigDecimal itemCost(String order) {
        return transaction().execute(status -> entityManager
                .createQuery("SELECT i.unitCost FROM OrderItemEntity i WHERE i.order.externalId = :id", BigDecimal.class)
                .setParameter("id", UUID.fromString(order))
                .getSingleResult());
    }

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;
}
