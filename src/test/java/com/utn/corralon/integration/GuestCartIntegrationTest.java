package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.cart.repository.CartTransferRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VHT-46: vista previa publica y transferencia idempotente del carrito de invitado, contra MySQL real.
 */
class GuestCartIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private CartTransferRepository transferRepository;

    // ------------------------------------------------------------------ vista previa publica

    @Test
    void preview_isPublic_pricesAndFlagsAvailability_andWritesNothing() throws Exception {
        ProductVariantEntity ok = createVariant(5);
        ProductVariantEntity low = createVariant(1);
        ProductVariantEntity off = createVariant(5);
        setVariantActive(off, false);
        UUID ghost = UUID.randomUUID();

        long cartsBefore = cartRepository.count();
        long transfersBefore = transferRepository.count();

        mockMvc.perform(post("/api/carts/guest/preview")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(items(line(ok, 2), line(low, 3), line(off, 1), line(ghost, 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cart.cartItems", hasSize(3)))
                .andExpect(jsonPath("$.cart.cartItems[0].unitPrice").value(100.00))
                .andExpect(jsonPath("$.cart.cartItems[0].availability").value("AVAILABLE"))
                .andExpect(jsonPath("$.cart.cartItems[1].availability").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.cart.cartItems[1].availableStock").value(1))
                .andExpect(jsonPath("$.cart.cartItems[2].availability").value("VARIANT_INACTIVE"))
                .andExpect(jsonPath("$.cart.totalAmount").value(200.00))
                .andExpect(jsonPath("$.cart.purchasable").value(false))
                .andExpect(jsonPath("$.unknownVariantIds[0]").value(ghost.toString()));

        assertThat(cartRepository.count()).isEqualTo(cartsBefore);
        assertThat(transferRepository.count()).isEqualTo(transfersBefore);
        assertThat(currentStock(ok)).isEqualTo(5);
    }

    @Test
    void preview_validatesLimitsInTheBackend() throws Exception {
        ProductVariantEntity variant = createVariant(5);

        // Cantidad 0, negativa, mayor al maximo, no entera y variante repetida: 400.
        preview(items(line(variant, 0))).andExpect(status().isBadRequest());
        preview(items(line(variant, -2))).andExpect(status().isBadRequest());
        preview(items(line(variant, 1000))).andExpect(status().isBadRequest());
        preview("{\"items\":[{\"productVariantId\":\"" + variant.getExternalId() + "\",\"quantity\":2.5}]}")
                .andExpect(status().isBadRequest());
        preview(items(line(variant, 1), line(variant, 2))).andExpect(status().isBadRequest());
        preview("{}").andExpect(status().isBadRequest());

        // Mas de 50 lineas distintas.
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            many.add(line(UUID.randomUUID(), 1));
        }
        preview(items(many.toArray(new String[0]))).andExpect(status().isBadRequest());

        // 50 lineas esta permitido.
        preview(items(many.subList(0, 50).toArray(new String[0]))).andExpect(status().isOk());
    }

    @Test
    void merge_requiresAuthentication_andCheckoutToo() throws Exception {
        ProductVariantEntity variant = createVariant(5);

        mockMvc.perform(post("/api/carts/merge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(merge(UUID.randomUUID(), "COMBINE", null, line(variant, 1))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/carts/checkout")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andExpect(status().isUnauthorized());

        // Solo la vista previa es publica: el resto del carrito sigue protegido.
        mockMvc.perform(get("/api/carts")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ combinar / reemplazar

    @Test
    void combine_onAnEmptyAccount_createsTheCart() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity a = createVariant(10);
        ProductVariantEntity b = createVariant(10);

        merge(token, UUID.randomUUID(), "COMBINE", null, line(a, 2), line(b, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.transferredLines").value(2))
                .andExpect(jsonPath("$.skippedLines").value(0))
                .andExpect(jsonPath("$.cart.cartItems", hasSize(2)))
                .andExpect(jsonPath("$.cart.totalAmount").value(300.00));
    }

    @Test
    void combine_sumsRepeatedVariants_andValidatesTheTotalStock() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity shared = createVariant(5);
        ProductVariantEntity onlyGuest = createVariant(5);

        addItem(token, shared, 2).andExpect(status().isOk());

        // 2 de la cuenta + 3 del invitado = 5, justo el stock.
        merge(token, UUID.randomUUID(), "COMBINE", null, line(shared, 3), line(onlyGuest, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cart.cartItems", hasSize(2)))
                .andExpect(jsonPath("$.cart.cartItems[?(@.productVariantExternalId=='" + shared.getExternalId()
                        + "')].quantity").value(5));

        // 5 + 1 = 6 > 5: no se transfiere nada (ni siquiera la linea que si alcanzaba).
        ProductVariantEntity other = createVariant(5);
        MvcResult result = merge(token, UUID.randomUUID(), "COMBINE", null, line(other, 1), line(shared, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_TRANSFER_UNAVAILABLE_ITEMS"))
                .andExpect(jsonPath("$.problems", hasSize(1)))
                .andExpect(jsonPath("$.problems[0].productVariantId").value(shared.getExternalId().toString()))
                .andExpect(jsonPath("$.problems[0].reason").value("INSUFFICIENT_STOCK"))
                .andExpect(jsonPath("$.problems[0].requestedQuantity").value(6))
                .andExpect(jsonPath("$.problems[0].availableStock").value(5))
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).contains("No se modificó");

        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cartItems", hasSize(2)));
    }

    @Test
    void combine_rejectsTotalsAboveTheLineLimit() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity big = createVariant(5000);

        addItem(token, big, 600).andExpect(status().isOk());

        merge(token, UUID.randomUUID(), "COMBINE", null, line(big, 500))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.problems[0].reason").value("QUANTITY_LIMIT"));
    }

    @Test
    void replace_leavesOnlyTheGuestCart() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity inAccount = createVariant(5);
        ProductVariantEntity shared = createVariant(9);
        ProductVariantEntity fresh = createVariant(9);

        addItem(token, inAccount, 2).andExpect(status().isOk());
        addItem(token, shared, 4).andExpect(status().isOk());

        merge(token, UUID.randomUUID(), "REPLACE", null, line(shared, 1), line(fresh, 2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cart.cartItems", hasSize(2)))
                .andExpect(jsonPath("$.cart.cartItems[?(@.productVariantExternalId=='" + shared.getExternalId()
                        + "')].quantity").value(1))
                .andExpect(jsonPath("$.cart.cartItems[?(@.productVariantExternalId=='" + fresh.getExternalId()
                        + "')].quantity").value(2));
    }

    // ------------------------------------------------------------------ atomicidad y SKIP

    @Test
    void unavailableLines_failAtomicallyByDefault_andSkipOnlyWhenAuthorized() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity ok = createVariant(5);
        ProductVariantEntity out = createVariant(0);

        addItem(token, createVariant(5), 1).andExpect(status().isOk());

        // Sin autorizacion: 409, el carrito de la cuenta queda como estaba.
        merge(token, UUID.randomUUID(), "REPLACE", null, line(ok, 1), line(out, 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.problems[0].reason").value("OUT_OF_STOCK"));

        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.cartItems", hasSize(1)));

        // Con autorizacion explicita (SKIP): pasan las disponibles y se informa el resto.
        merge(token, UUID.randomUUID(), "REPLACE", "SKIP", line(ok, 1), line(out, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transferredLines").value(1))
                .andExpect(jsonPath("$.skippedLines").value(1))
                .andExpect(jsonPath("$.skipped[0].reason").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.cart.cartItems", hasSize(1)))
                .andExpect(jsonPath("$.cart.cartItems[0].productVariantExternalId").value(ok.getExternalId().toString()));
    }

    @Test
    void skip_withNothingTransferable_doesNotEmptyTheAccountCart() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity out = createVariant(0);
        addItem(token, createVariant(5), 1).andExpect(status().isOk());

        merge(token, UUID.randomUUID(), "REPLACE", "SKIP", line(out, 1))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.cartItems", hasSize(1)));
    }

    @Test
    void unknownVariantInTheGuestCart_isReportedAsNotFound() throws Exception {
        String token = registerCustomer();

        merge(token, UUID.randomUUID(), "COMBINE", null, line(UUID.randomUUID(), 1))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.problems[0].reason").value("NOT_FOUND"));
    }

    @Test
    void mergeRequest_isValidatedInTheBackend() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(5);

        merge(token, UUID.randomUUID(), "COMBINE", null, line(variant, 0)).andExpect(status().isBadRequest());
        merge(token, UUID.randomUUID(), "COMBINE", null, line(variant, 1000)).andExpect(status().isBadRequest());
        merge(token, UUID.randomUUID(), "COMBINE", null, line(variant, 1), line(variant, 1))
                .andExpect(status().isBadRequest());
        merge(token, UUID.randomUUID(), "COMBINE", null).andExpect(status().isBadRequest());
        merge(token, UUID.randomUUID(), "MEZCLAR", null, line(variant, 1)).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/carts/merge")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mergeJson("no-es-uuid", "COMBINE", null, line(variant, 1))))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ idempotencia

    @Test
    void sameTransferIdAndContent_isAppliedOnce_evenAfterTheCartChanged() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(20);
        UUID transferId = UUID.randomUUID();

        merge(token, transferId, "COMBINE", null, line(variant, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.cart.cartItems[0].quantity").value(3));

        // Reintento (doble clic, otra pestana, reintento de red): no vuelve a sumar.
        merge(token, transferId, "COMBINE", null, line(variant, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.transferredLines").value(1))
                .andExpect(jsonPath("$.cart.cartItems[0].quantity").value(3));

        // La persona cambia la cantidad en su carrito y el reintento tardio tampoco la pisa.
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/carts/items/{id}", variant.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\": 7}"))
                .andExpect(status().isOk());

        merge(token, transferId, "COMBINE", null, line(variant, 3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.cart.cartItems[0].quantity").value(7));

        // El orden de las lineas no cambia el contenido.
        ProductVariantEntity other = createVariant(5);
        UUID second = UUID.randomUUID();
        merge(token, second, "COMBINE", null, line(variant, 1), line(other, 1)).andExpect(status().isOk());
        merge(token, second, "COMBINE", null, line(other, 1), line(variant, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));

        assertThat(transferRepository.count()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void sameTransferIdWithDifferentContent_isRejectedWith409() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(20);
        UUID transferId = UUID.randomUUID();

        merge(token, transferId, "COMBINE", null, line(variant, 3)).andExpect(status().isOk());

        // Otra cantidad, otra estrategia u otra politica con el mismo transferId: 409.
        merge(token, transferId, "COMBINE", null, line(variant, 4))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(containsString("contenido diferente")));
        merge(token, transferId, "REPLACE", null, line(variant, 3)).andExpect(status().isConflict());
        merge(token, transferId, "COMBINE", "SKIP", line(variant, 3)).andExpect(status().isConflict());

        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.cartItems[0].quantity").value(3));
    }

    @Test
    void aRejectedTransfer_isNotRecorded_soItCanBeRetriedAfterAdjusting() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(2);
        UUID transferId = UUID.randomUUID();

        merge(token, transferId, "COMBINE", null, line(variant, 5)).andExpect(status().isConflict());
        long recorded = transferRepository.count();

        // El stock se repone y el mismo intento (mismo transferId y contenido) ahora se aplica.
        transaction().executeWithoutResult(s -> {
            ProductVariantEntity v = productVariantRepository.findById(variant.getId()).orElseThrow();
            v.setStock(10);
            productVariantRepository.save(v);
        });

        merge(token, transferId, "COMBINE", null, line(variant, 5))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.cart.cartItems[0].quantity").value(5));
        assertThat(transferRepository.count()).isEqualTo(recorded + 1);
    }

    @Test
    void transfersAreScopedPerAccount() throws Exception {
        String first = registerCustomer();
        String second = registerCustomer();
        ProductVariantEntity variant = createVariant(20);
        UUID transferId = UUID.randomUUID();

        merge(first, transferId, "COMBINE", null, line(variant, 1)).andExpect(status().isOk());
        merge(second, transferId, "COMBINE", null, line(variant, 1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false));
    }

    @Test
    void simultaneousRequestsWithTheSameTransferId_applyItOnlyOnce() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(50);
        UUID transferId = UUID.randomUUID();
        String body = mergeJson(transferId.toString(), "COMBINE", null, line(variant, 2));

        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return mockMvc.perform(post("/api/carts/merge")
                                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andReturn().getResponse().getStatus();
            }));
        }

        ready.await();
        go.countDown();

        int ok = 0;
        for (Future<Integer> result : results) {
            int code = result.get();
            // Toda respuesta es exito (aplicada o repetida) o, a lo sumo, un conflicto de bloqueo reintentable.
            assertThat(code).isIn(200, 409);
            if (code == 200) {
                ok++;
            }
        }
        pool.shutdown();

        assertThat(ok).isGreaterThanOrEqualTo(1);
        mockMvc.perform(get("/api/carts").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(jsonPath("$.cartItems", hasSize(1)))
                .andExpect(jsonPath("$.cartItems[0].quantity").value(2));
    }

    @Test
    void theIdempotencyRecordSurvivesAnApplicationRestart_becauseItLivesInTheDatabase() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(20);
        UUID transferId = UUID.randomUUID();

        merge(token, transferId, "COMBINE", null, line(variant, 2)).andExpect(status().isOk());

        // El registro esta en la tabla (no en memoria): un reinicio no lo pierde.
        Long userId = userRepository.findByEmail(emailOf(token)).orElseThrow().getId();
        assertThat(transferRepository.findByUserIdAndTransferId(userId, transferId.toString())).isPresent();
    }

    // ------------------------------------------------------------------ ayudas

    private String emailOf(String token) throws Exception {
        String body = mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.email");
    }

    private ResultActions preview(String body) throws Exception {
        return mockMvc.perform(post("/api/carts/guest/preview")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions merge(String token, UUID transferId, String strategy, String policy, String... lines)
            throws Exception {
        return mockMvc.perform(post("/api/carts/merge")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(mergeJson(transferId.toString(), strategy, policy, lines)));
    }

    private static String merge(UUID transferId, String strategy, String policy, String... lines) {
        return mergeJson(transferId.toString(), strategy, policy, lines);
    }

    private static String mergeJson(String transferId, String strategy, String policy, String... lines) {
        return "{\"transferId\":\"" + transferId + "\",\"strategy\":\"" + strategy + "\""
                + (policy != null ? ",\"onUnavailable\":\"" + policy + "\"" : "")
                + ",\"items\":[" + String.join(",", lines) + "]}";
    }

    private static String items(String... lines) {
        return "{\"items\":[" + String.join(",", lines) + "]}";
    }

    private static String line(ProductVariantEntity variant, int quantity) {
        return line(variant.getExternalId(), quantity);
    }

    private static String line(UUID variantId, int quantity) {
        return "{\"productVariantId\":\"" + variantId + "\",\"quantity\":" + quantity + "}";
    }

    private ResultActions addItem(String token, ProductVariantEntity variant, int quantity) throws Exception {
        return mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(line(variant, quantity)));
    }

    private void setVariantActive(ProductVariantEntity variant, boolean active) {
        transaction().executeWithoutResult(status -> {
            ProductVariantEntity managed = productVariantRepository.findById(variant.getId()).orElseThrow();
            managed.setActive(active);
            productVariantRepository.save(managed);
        });
    }
}
