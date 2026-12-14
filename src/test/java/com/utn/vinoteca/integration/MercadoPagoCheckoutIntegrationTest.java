package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderEntity;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderRepository;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderStatus;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Checkout Pro contra un servidor local que hace de Mercado Pago: nada sale de la maquina. */
@ExtendWith(OutputCaptureExtension.class)
class MercadoPagoCheckoutIntegrationTest extends AbstractHttpIntegrationTest {

    private static final String TOKEN = "token-de-prueba-que-no-debe-aparecer";
    private static final HttpServer STUB = start();
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();
    private static final List<String> AUTHORIZATIONS = new CopyOnWriteArrayList<>();
    private static final List<String> KEYS = new CopyOnWriteArrayList<>();
    private static final AtomicInteger CREATED = new AtomicInteger();
    private static final java.util.Map<String, String> REMOTE = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile int replyStatus = 201;
    private static volatile java.util.function.UnaryOperator<String> replyBody;
    private static volatile Runnable beforeReply;

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/orders", exchange -> {
                // Antes de crear otra order se consulta y se cierra la anterior.
                if (!exchange.getRequestURI().getPath().equals("/v1/orders") || exchange.getRequestMethod().equals("GET")) {
                    existingOrder(exchange);
                    return;
                }
                String sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                REQUESTS.add(sent);
                AUTHORIZATIONS.add(exchange.getRequestHeaders().getFirst("Authorization"));
                KEYS.add(exchange.getRequestHeaders().getFirst("X-Idempotency-Key"));
                if (beforeReply != null) {
                    beforeReply.run();
                }
                String body = replyBody != null ? replyBody.apply(sent) : reply(sent);
                if (replyStatus == 201 && replyBody == null) {
                    REMOTE.put(JsonPath.read(body, "$.id"), body);
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(replyStatus, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.createContext("/users/me", exchange -> {
                byte[] bytes = ("{\"id\": 123456, \"site_id\": \"MLA\", \"tags\": [\"test_user\"], "
                        + "\"test_data\": {\"test_user\": true}}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.setExecutor(Executors.newCachedThreadPool());
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void existingOrder(com.sun.net.httpserver.HttpExchange exchange) throws IOException {
        String[] path = exchange.getRequestURI().getPath().split("/");
        String id = path[3];
        if (path.length > 4) {
            REMOTE.computeIfPresent(id, (key, json) -> json.replace("\"created\"", "\"canceled\""));
        }
        byte[] bytes = REMOTE.getOrDefault(id, "{}").getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(REMOTE.containsKey(id) ? 200 : 404, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    /** Lo minimo que el cliente lee de la respuesta documentada de Orders API. */
    private static String reply(String sent) {
        String id = "ORD-" + CREATED.incrementAndGet() + "-" + UUID.randomUUID();
        return "{\"id\": \"" + id + "\", \"status\": \"created\", \"user_id\": \"123456\", \"currency\": \"ARS\", "
                + "\"external_reference\": \"" + JsonPath.<String>read(sent, "$.external_reference") + "\", "
                + "\"total_amount\": \"" + JsonPath.<String>read(sent, "$.total_amount") + "\", "
                + "\"checkout_url\": \"https://www.mercadopago.com.ar/checkout/v1/redirect?order_id=" + id + "\"}";
    }

    @DynamicPropertySource
    static void mercadoPago(DynamicPropertyRegistry registry) {
        registry.add("app.mercadopago.enabled", () -> "true");
        registry.add("app.mercadopago.mode", () -> "test");
        registry.add("app.mercadopago.test.access-token", () -> TOKEN);
        registry.add("app.mercadopago.test.collector-id", () -> "123456");
        registry.add("app.mercadopago.test.return-url", () -> "https://example.test/retorno");
        registry.add("app.mercadopago.identity-url",
                () -> "http://127.0.0.1:" + STUB.getAddress().getPort() + "/users/me");
        registry.add("app.mercadopago.base-url", () -> "http://127.0.0.1:" + STUB.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        STUB.stop(0);
    }

    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private MercadoPagoOrderRepository checkouts;
    @Autowired private com.utn.vinoteca.features.payment.service.TransferSettingsService settingsService;

    @BeforeEach
    void reset() {
        REQUESTS.clear();
        AUTHORIZATIONS.clear();
        KEYS.clear();
        replyStatus = 201;
        replyBody = null;
        beforeReply = null;
        settingsService.update(new com.utn.vinoteca.features.payment.dto.TransferSettingsRequestDTO(
                "Titular de Prueba", "Banco de Prueba", "0000000000000000000000", "prueba.alias", "2235580912"), "nadie");
    }

    @Test
    void createsOnePreference_withBackendData_andReusesIt(CapturedOutput output) throws Exception {
        String email = "comprador-" + shortId() + "@test.com";
        String token = registerCustomer(email);
        UUID order = order(token, createVariant(5));
        LocalDateTime deadline = stored(order).getExpiresAt();

        // Lo que mande el navegador no cuenta: ni importe, ni moneda, ni referencia.
        String url = JsonPath.read(mockMvc.perform(post(path(order)).header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 1, \"currency\": \"USD\", \"externalReference\": \"otra\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.checkoutUrl");
        checkout(token, order).andExpect(status().isOk()).andExpect(jsonPath("$.checkoutUrl").value(url));

        assertThat(REQUESTS).hasSize(1);
        assertThat(AUTHORIZATIONS).containsExactly("Bearer " + TOKEN);
        PaymentEntity payment = payment(order);
        MercadoPagoOrderEntity saved = checkouts.findByPayment_IdOrderById(payment.getId()).get(0);
        assertThat(KEYS).containsExactly(saved.getExternalId().toString());
        String sent = REQUESTS.get(0);
        assertThat(JsonPath.<String>read(sent, "$.type")).isEqualTo("online");
        assertThat(JsonPath.<String>read(sent, "$.processing_mode")).isEqualTo("manual");
        assertThat(JsonPath.<String>read(sent, "$.capture_mode")).isEqualTo("automatic_async");
        assertThat(JsonPath.<String>read(sent, "$.external_reference")).isEqualTo(payment.getExternalId().toString());
        assertThat(new BigDecimal(JsonPath.<String>read(sent, "$.total_amount")))
                .isEqualByComparingTo(stored(order).getTotal());
        BigDecimal sum = JsonPath.<List<String>>read(sent, "$.items[*].unit_price").stream()
                .map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum).isEqualByComparingTo(stored(order).getTotal());
        assertThat(JsonPath.<List<String>>read(sent, "$.config.payment_method.not_allowed_types"))
                .containsExactly("ticket", "atm");
        assertThat(JsonPath.<String>read(sent, "$.expiration_time")).isIn("PT57M", "PT58M");
        assertThat(saved.getMpExpiresAt()).isBefore(deadline);
        assertThat(saved.getMpOrderId()).startsWith("ORD-");
        assertThat(saved.getMpStatus()).isEqualTo("created");
        assertThat(JsonPath.<String>read(sent, "$.config.online.success_url")).isEqualTo("https://example.test/retorno");
        assertThat(sent).doesNotContain(email, "payer", "Lopez", "otra", "USD", "notification");

        assertThat(payment.getPaymentMethod()).isEqualTo(PaymentMethod.MERCADO_PAGO);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getAmount()).isEqualByComparingTo(stored(order).getTotal());
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(stored(order).getExpiresAt()).isEqualTo(deadline);
        assertThat(statuses(order)).containsExactly(MercadoPagoOrderStatus.READY);
        assertThat(output.getAll()).doesNotContain(TOKEN);
    }

    @Test
    void onlyTheOwner_canStartThePayment() throws Exception {
        String owner = registerCustomer();
        UUID order = order(owner, createVariant(5));

        checkout(registerCustomer(), order).andExpect(status().isForbidden());
        checkout(adminToken(), order).andExpect(status().isForbidden());
        mockMvc.perform(post(path(order))).andExpect(status().isUnauthorized());
        checkout(owner, UUID.randomUUID()).andExpect(status().isNotFound());

        assertThat(REQUESTS).isEmpty();
        assertThat(paymentRepository.findByOrder_ExternalId(order)).isEmpty();
    }

    @Test
    void paidCancelledOrExpiredOrders_getNoPreference() throws Exception {
        String token = registerCustomer();
        UUID paid = order(token, createVariant(5));
        update(paid, o -> o.setStatus(OrderStatus.PAID));
        UUID cancelled = order(token, createVariant(5));
        update(cancelled, o -> o.setStatus(OrderStatus.CANCELLED));
        UUID expired = order(token, createVariant(5));
        update(expired, o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));

        for (UUID order : List.of(paid, cancelled, expired)) {
            checkout(token, order).andExpect(status().isConflict());
        }
        assertThat(REQUESTS).isEmpty();
    }

    @Test
    void aTransferInProgress_blocksIt_untilItIsDropped() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        pay(token, order, "TRANSFER").andExpect(status().isOk());
        checkout(token, order).andExpect(status().isConflict());

        transfer(token, order, "declare").andExpect(status().isOk());
        checkout(token, order).andExpect(status().isConflict());
        assertThat(payment(order).getPaymentMethod()).isEqualTo(PaymentMethod.TRANSFER);

        UUID other = order(token, createVariant(5));
        pay(token, other, "TRANSFER");
        transfer(token, other, "cancel").andExpect(status().isOk());
        LocalDateTime deadline = stored(other).getExpiresAt();

        checkout(token, other).andExpect(status().isOk());
        assertThat(payment(other).getPaymentMethod()).isEqualTo(PaymentMethod.MERCADO_PAGO);
        assertThat(stored(other).getExpiresAt()).isEqualTo(deadline);
        assertThat(paymentRepository.findAll().stream().filter(p -> p.getId().equals(payment(other).getId()))).hasSize(1);
        assertThat(REQUESTS).hasSize(1);
    }

    @Test
    void theGenericEndpoint_cannotStartMercadoPago() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));

        pay(token, order, "MERCADO_PAGO").andExpect(status().isConflict());

        assertThat(paymentRepository.findByOrder_ExternalId(order)).isEmpty();
        assertThat(REQUESTS).isEmpty();
    }

    @Test
    void aDoubleClick_asksMercadoPagoOnce() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        CountDownLatch asking = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        beforeReply = () -> {
            asking.countDown();
            await(release);
        };

        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> statusCode(token, order));
        assertThat(asking.await(5, TimeUnit.SECONDS)).isTrue();
        // La primera sigue esperando respuesta: la base no queda bloqueada y la segunda contesta enseguida.
        checkout(token, order).andExpect(status().isConflict());
        release.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(REQUESTS).hasSize(1);
        assertThat(statuses(order)).containsExactly(MercadoPagoOrderStatus.READY);
    }

    @Test
    void simultaneousRequests_leaveASingleActivePreference() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));

        List<CompletableFuture<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            calls.add(CompletableFuture.supplyAsync(() -> statusCode(token, order)));
        }
        for (CompletableFuture<Integer> call : calls) {
            assertThat(call.get(15, TimeUnit.SECONDS)).isIn(200, 409);
        }

        assertThat(REQUESTS).hasSize(1);
        assertThat(statuses(order)).containsExactly(MercadoPagoOrderStatus.READY);
    }

    @Test
    void anExpiredOrAbandonedPreference_isReplaced() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        checkout(token, order).andExpect(status().isOk());

        update(order, o -> o.setExpiresAt(o.getExpiresAt().plusHours(1)));
        checkout(token, order).andExpect(status().isOk());
        assertThat(statuses(order))
                .containsExactly(MercadoPagoOrderStatus.SUPERSEDED, MercadoPagoOrderStatus.READY);

        // Como si la respuesta hubiera llegado y el guardado fallado.
        change(order, c -> {
            c.setStatus(MercadoPagoOrderStatus.CREATING);
            c.setMpOrderId(null);
            c.setCreatedAt(AppTime.now().minusMinutes(5));
            c.setUpdatedAt(AppTime.now().minusMinutes(5));
        });
        checkout(token, order).andExpect(status().isOk());

        assertThat(statuses(order)).containsExactly(MercadoPagoOrderStatus.SUPERSEDED,
                MercadoPagoOrderStatus.SUPERSEDED, MercadoPagoOrderStatus.READY);
        assertThat(REQUESTS).hasSize(3);
        assertThat(KEYS).doesNotHaveDuplicates();
    }

    @Test
    void rejectionsAndInvalidAnswers_areReported_andTheNextTryUsesANewKey(CapturedOutput output) throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));

        replyStatus = 400;
        checkout(token, order).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("MERCADOPAGO_REJECTED"));
        replyStatus = 201;
        List<java.util.function.UnaryOperator<String>> invalid = List.of(
                sent -> "no es json",
                sent -> "{}",
                sent -> reply(sent).replace("www.mercadopago.com.ar", "otro.example"),
                sent -> reply(sent).replace("123456", "999999"),
                sent -> reply(sent).replace("\"total_amount\": \"", "\"total_amount\": \"1"),
                sent -> reply(sent).replace("\"external_reference\": \"", "\"external_reference\": \"x"),
                sent -> reply(sent).replace("\"ARS\"", "\"USD\""));
        for (java.util.function.UnaryOperator<String> answer : invalid) {
            replyBody = answer;
            checkout(token, order).andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.code").value("MERCADOPAGO_BAD_RESPONSE"));
        }
        assertThat(statuses(order)).hasSize(8).containsOnly(MercadoPagoOrderStatus.FAILED);

        replyBody = null;
        checkout(token, order).andExpect(status().isOk());
        assertThat(KEYS).hasSize(9).doesNotHaveDuplicates();
        assertThat(payment(order).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(output.getAll()).doesNotContain(TOKEN);
    }

    @Test
    void whenTheOutcomeIsUnknown_theSameKeyAndContentAreSentAgain() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));

        for (int unknown : new int[]{500, 423, 429}) {
            replyStatus = unknown;
            checkout(token, order).andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.code").value("MERCADOPAGO_COMMUNICATION"));
        }
        assertThat(statuses(order)).containsExactly(MercadoPagoOrderStatus.UNCONFIRMED);
        replyStatus = 201;
        checkout(token, order).andExpect(status().isOk());

        assertThat(KEYS).hasSize(4).containsOnly(KEYS.get(0));
        assertThat(REQUESTS).containsOnly(REQUESTS.get(0));
        assertThat(statuses(order)).containsExactly(MercadoPagoOrderStatus.READY);
    }

    @Test
    void aPurchaseAboutToExpire_getsNoOrder() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        update(order, o -> o.setExpiresAt(AppTime.now().plusMinutes(4)));

        checkout(token, order).andExpect(status().isConflict());

        assertThat(REQUESTS).isEmpty();
    }

    @Test
    void anOrderCancelledWhileAsking_doesNotDeliverTheLink() throws Exception {
        String token = registerCustomer();
        UUID order = order(token, createVariant(5));
        beforeReply = () -> update(order, o -> o.setStatus(OrderStatus.CANCELLED));

        checkout(token, order).andExpect(status().isConflict());

        assertThat(statuses(order)).containsExactly(MercadoPagoOrderStatus.SUPERSEDED);
    }

    // ------------------------------------------------------------ ayudas

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String path(UUID order) {
        return "/api/payments/order/" + order + "/mercadopago/checkout";
    }

    private ResultActions checkout(String token, UUID order) throws Exception {
        return mockMvc.perform(post(path(order)).header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private int statusCode(String token, UUID order) {
        try {
            return checkout(token, order).andReturn().getResponse().getStatus();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private UUID order(String token, ProductVariantEntity variant) throws Exception {
        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 2}"))
                .andExpect(status().is2xxSuccessful());
        return UUID.fromString(JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andReturn().getResponse().getContentAsString(), "$.externalId"));
    }

    private ResultActions pay(String token, UUID order, String method) throws Exception {
        return mockMvc.perform(post("/api/payments/pay").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + order + "\", \"paymentMethod\": \"" + method + "\"}"));
    }

    private ResultActions transfer(String token, UUID order, String action) throws Exception {
        return mockMvc.perform(post("/api/payments/order/" + order + "/transfer/" + action)
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private OrderEntity stored(UUID order) {
        return transaction().execute(s -> orderRepository.findByExternalId(order).orElseThrow());
    }

    private void update(UUID order, java.util.function.Consumer<OrderEntity> change) {
        transaction().executeWithoutResult(s -> change.accept(orderRepository.findByExternalId(order).orElseThrow()));
    }

    private PaymentEntity payment(UUID order) {
        return paymentRepository.findByOrder_ExternalId(order).orElseThrow();
    }

    private List<MercadoPagoOrderStatus> statuses(UUID order) {
        return checkouts.findByPayment_IdOrderById(payment(order).getId()).stream()
                .map(MercadoPagoOrderEntity::getStatus).toList();
    }

    /** Modifica la preferencia mas reciente del pedido. */
    private void change(UUID order, java.util.function.Consumer<MercadoPagoOrderEntity> change) {
        Long paymentId = payment(order).getId();
        transaction().executeWithoutResult(s -> {
            List<MercadoPagoOrderEntity> all = checkouts.findByPayment_IdOrderById(paymentId);
            change.accept(all.get(all.size() - 1));
        });
    }
}
