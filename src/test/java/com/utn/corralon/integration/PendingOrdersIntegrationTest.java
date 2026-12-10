package com.utn.corralon.integration;

import com.utn.corralon.config.AppTime;
import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 4: recuperacion de ordenes pendientes de pago, separacion entre la
 * orden confirmada y el carrito nuevo, y limite de dos ordenes pendientes.
 */
class PendingOrdersIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Test
    void pendingOrder_canBeRecovered_andIsNotAffectedByTheNewCart() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity ordered = createVariant(10);
        ProductVariantEntity addedLater = createVariant(10);

        addItem(token, ordered, 2).andExpect(status().isOk());
        String orderId = orderIdOf(checkout(token, key()).andExpect(status().isCreated()));

        // El carrito quedo vacio y el stock reservado.
        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.cartItems", hasSize(0)));
        assertThat(currentStock(ordered)).isEqualTo(8);

        // El cliente sigue comprando: arma un carrito nuevo y cambia cantidades.
        addItem(token, addedLater, 3).andExpect(status().isOk());
        addItem(token, ordered, 1).andExpect(status().isOk());

        // La orden pendiente conserva productos, cantidades, precios y total.
        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].externalId").value(orderId))
                .andExpect(jsonPath("$[0].status").value("PENDING_PAYMENT"))
                .andExpect(jsonPath("$[0].total").value(200.00))
                .andExpect(jsonPath("$[0].expiresAt").isNotEmpty())
                .andExpect(jsonPath("$[0].items", hasSize(1)))
                .andExpect(jsonPath("$[0].items[0].quantity").value(2))
                .andExpect(jsonPath("$[0].items[0].unitPrice").value(100.00))
                .andExpect(jsonPath("$[0].items[0].variantAttribute").value("750 ml"))
                .andExpect(jsonPath("$[0].items[0].productName").value(productOf(ordered).getName()));

        // Y el carrito nuevo no incluye lo ya confirmado.
        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.cartItems", hasSize(2)))
                .andExpect(jsonPath("$.totalAmount").value(400.00));

        // Se puede continuar con el pago de la orden recuperada.
        pay(token, orderId).andExpect(jsonPath("$.status").value("PENDING"));
        confirmPayment(orderId);

        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$", hasSize(0)));
        // Pagar no toca el carrito ni devuelve stock.
        assertThat(currentStock(ordered)).isEqualTo(8);
    }

    @Test
    void cancellingAPendingOrder_releasesItsStockOnce() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);

        addItem(token, variant, 5).andExpect(status().isOk());
        String orderId = orderIdOf(checkout(token, key()).andExpect(status().isCreated()));
        assertThat(currentStock(variant)).isZero();

        cancel(token, orderId).andExpect(status().isNoContent());
        assertThat(currentStock(variant)).isEqualTo(5);

        // Cancelar de nuevo no devuelve stock otra vez.
        cancel(token, orderId).andExpect(status().is4xxClientError());
        assertThat(currentStock(variant)).isEqualTo(5);

        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void customer_canHaveAtMostTwoPendingOrders() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(20);

        addItem(token, variant, 1).andExpect(status().isOk());
        String first = orderIdOf(checkout(token, key()).andExpect(status().isCreated()));

        addItem(token, variant, 1).andExpect(status().isOk());
        String secondKey = key();
        String second = orderIdOf(checkout(token, secondKey).andExpect(status().isCreated()));

        // Tercera: rechazada con un mensaje claro, sin tocar stock ni carrito.
        addItem(token, variant, 1).andExpect(status().isOk());
        checkout(token, key())
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("2")))
                .andExpect(content().string(containsString("pendientes de pago")));

        assertThat(currentStock(variant)).isEqualTo(18);
        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.cartItems", hasSize(1)));

        // Reintentar la confirmacion de la SEGUNDA (misma clave) sigue
        // devolviendo esa orden: el limite no rompe la idempotencia.
        MvcResult replay = checkout(token, secondKey).andExpect(status().isOk()).andReturn();
        assertThat(JsonPath.<String>read(replay.getResponse().getContentAsString(), "$.externalId"))
                .isEqualTo(second);
        assertThat(currentStock(variant)).isEqualTo(18);

        // Cancelar una libera un lugar (y su stock)...
        cancel(token, first).andExpect(status().isNoContent());
        assertThat(currentStock(variant)).isEqualTo(19);
        checkout(token, key()).andExpect(status().isCreated());

        // ...y pagar otra, tambien.
        addItem(token, variant, 1).andExpect(status().isOk());
        checkout(token, key()).andExpect(status().isConflict());
        pay(token, second).andExpect(jsonPath("$.status").value("PENDING"));
        confirmPayment(second);
        checkout(token, key()).andExpect(status().isCreated());

        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void expiredOrder_stopsCounting_evenBeforeTheCleanupProcessRuns() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(20);

        List<String> orders = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            addItem(token, variant, 1).andExpect(status().isOk());
            orders.add(orderIdOf(checkout(token, key()).andExpect(status().isCreated())));
        }

        // El plazo de la primera ya paso, pero el proceso de vencimiento aun no la cancelo.
        expire(orders.get(0));

        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].externalId").value(orders.get(1)));

        addItem(token, variant, 1).andExpect(status().isOk());
        checkout(token, key()).andExpect(status().isCreated());

        // Y una orden vencida no se puede pagar.
        pay(token, orders.get(0)).andExpect(status().isConflict());
    }

    @Test
    void simultaneousConfirmations_neverExceedTheLimit() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(50);

        addItem(token, variant, 1).andExpect(status().isOk());
        checkout(token, key()).andExpect(status().isCreated());
        addItem(token, variant, 1).andExpect(status().isOk());

        // Seis confirmaciones a la vez, cada una con su propia clave.
        List<Callable<Integer>> attempts = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            attempts.add(() -> checkout(token, key()).andReturn().getResponse().getStatus());
        }

        List<Integer> statuses = runAtTheSameTime(attempts);

        assertThat(statuses.stream().filter(code -> code == 201)).hasSize(1);
        assertThat(statuses.stream().filter(code -> code != 201)).allMatch(code -> code == 409);

        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$", hasSize(2)));
        // Una unidad por cada una de las dos ordenes: sin reservas duplicadas.
        assertThat(currentStock(variant)).isEqualTo(48);
    }

    @Test
    void pendingOrders_areOnlyThoseOfTheAuthenticatedCustomer() throws Exception {
        String owner = registerCustomer();
        String other = registerCustomer();
        ProductVariantEntity variant = createVariant(5);

        addItem(owner, variant, 1).andExpect(status().isOk());
        checkout(owner, key()).andExpect(status().isCreated());

        mockMvc.perform(get("/api/orders/user/pending").header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        mockMvc.perform(get("/api/orders/user/pending")).andExpect(status().isUnauthorized());
    }

    // ---------- helpers ----------

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private ResultActions addItem(String token, ProductVariantEntity variant, int quantity) throws Exception {
        return mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": " + quantity + "}"));
    }

    private ResultActions checkout(String token, String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/carts/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .header("Idempotency-Key", idempotencyKey)
                .param("deliveryType", "PICKUP"));
    }

    private ResultActions pay(String token, String orderId) throws Exception {
        return mockMvc.perform(post("/api/payments/pay")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + orderId + "\", \"paymentMethod\": \"TRANSFER\"}"));
    }

    private ResultActions cancel(String token, String orderId) throws Exception {
        return mockMvc.perform(post("/api/orders/{id}/cancel", orderId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private String orderIdOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.externalId");
    }

    private void expire(String orderId) {
        transaction().executeWithoutResult(status -> {
            var order = orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow();
            assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
            order.setExpiresAt(AppTime.now().minusMinutes(1));
        });
    }

    private <T> List<T> runAtTheSameTime(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(120, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
