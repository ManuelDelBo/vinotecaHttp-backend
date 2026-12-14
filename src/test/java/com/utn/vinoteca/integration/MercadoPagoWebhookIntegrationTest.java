package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.notifications.entity.NotificationEntity;
import com.utn.vinoteca.features.notifications.enums.NotificationType;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.order.service.IOrderLifecycleService;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAdjustmentRepository;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptResolver;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderEntity;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderProcessor;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderRepository;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderStatus;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoProperties;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoReconciliationScheduler;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTransactionEntity;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTransactionRepository;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoVerdict;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoWebhookEventEntity;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoWebhookEventRepository;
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

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Webhooks de Mercado Pago contra un servidor local que hace de Mercado Pago: nada sale de la maquina. Las firmas se
 * calculan aca con el procedimiento del SDK oficial; que Orders API firme asi es lo que falta confirmar en Sandbox.
 */
@ExtendWith(OutputCaptureExtension.class)
class MercadoPagoWebhookIntegrationTest extends AbstractHttpIntegrationTest {

    private static final String TOKEN = "token-de-prueba-que-no-debe-aparecer";
    private static final String SECRET = "secreto-de-firma-que-no-debe-aparecer";
    private static final String COLLECTOR = "123456";

    private static final HttpServer STUB = start();
    private static final Map<String, String> REMOTE = new ConcurrentHashMap<>();
    private static final List<String> GETS = new CopyOnWriteArrayList<>();
    private static final List<String> CANCELS = new CopyOnWriteArrayList<>();
    private static final List<String> AUTHORIZATIONS = new CopyOnWriteArrayList<>();
    private static final AtomicInteger CREATED = new AtomicInteger();
    private static final AtomicInteger VERSION = new AtomicInteger();
    private static volatile int getStatus = 200;

    // ------------------------------------------------------------ servidor que hace de Mercado Pago

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/orders", MercadoPagoWebhookIntegrationTest::handle);
            server.createContext("/users/me", exchange -> {
                byte[] bytes = ("{\"id\": " + COLLECTOR + ", \"site_id\": \"MLA\", \"tags\": [\"test_user\"], "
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

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String method = exchange.getRequestMethod();
        String sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        AUTHORIZATIONS.add(exchange.getRequestHeaders().getFirst("Authorization"));
        int code = 200;
        String body = "{}";

        if (method.equals("POST") && path.equals("/v1/orders")) {
            String id = "ORD" + CREATED.incrementAndGet() + UUID.randomUUID().toString().replace("-", "");
            code = 201;
            Remote created = new Remote(id, JsonPath.read(sent, "$.external_reference"),
                    new BigDecimal((String) JsonPath.read(sent, "$.total_amount")));
            body = created.json().replace("\"checkout_url\": null",
                    "\"checkout_url\": \"https://www.mercadopago.com.ar/checkout/v1/redirect?order_id=" + id + "\"");
            REMOTE.put(id, created.json());
        } else if (method.equals("POST") && path.endsWith("/cancel")) {
            String id = path.substring("/v1/orders/".length(), path.length() - "/cancel".length());
            CANCELS.add(id);
            String current = REMOTE.get(id);
            if (current != null && current.contains("\"status\": \"created\"")) {
                REMOTE.put(id, current.replace("\"status\": \"created\"", "\"status\": \"canceled\"")
                        .replaceAll("\"last_updated_date\": \"[^\"]*\"", "\"last_updated_date\": \"" + stamp() + "\""));
                body = REMOTE.get(id);
            } else {
                code = 409;
                body = "{\"errors\":[{\"code\":\"cannot_cancel_order\"}]}";
            }
        } else if (method.equals("GET")) {
            String id = path.substring("/v1/orders/".length());
            GETS.add(id);
            if (getStatus != 200) {
                code = getStatus;
            } else if (REMOTE.containsKey(id)) {
                body = REMOTE.get(id);
            } else {
                code = 404;
            }
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static String stamp() {
        return Instant.parse("2026-12-10T10:00:00Z").plusSeconds(VERSION.incrementAndGet()).toString();
    }

    /** La respuesta de GET /v1/orders/{id}, con lo minimo que el sistema lee. */
    static final class Remote {
        final String id;
        String reference;
        BigDecimal total;
        String status = "created";
        String detail = "created";
        String user = COLLECTOR;
        String currency = "ARS";
        final List<String> payments = new ArrayList<>();
        final List<String> refunds = new ArrayList<>();
        final List<String> chargebacks = new ArrayList<>();
        String updated;

        Remote(String id, String reference, BigDecimal total) {
            this.id = id;
            this.reference = reference;
            this.total = total;
        }

        Remote state(String status, String detail) {
            this.status = status;
            this.detail = detail;
            return this;
        }

        Remote payment(String id, String status, String detail, BigDecimal paid) {
            payments.add("{\"id\": \"" + id + "\", \"status\": \"" + status + "\", \"status_detail\": \"" + detail
                    + "\", \"amount\": \"" + total.toPlainString() + "\", \"paid_amount\": \""
                    + paid.toPlainString() + "\"}");
            return this;
        }

        Remote refund(String id, String paymentId, String amount, String status) {
            refunds.add("{\"id\": \"" + id + "\", \"transaction_id\": \"" + paymentId + "\", \"amount\": \"" + amount
                    + "\", \"status\": \"" + status + "\"}");
            return this;
        }

        Remote chargeback(String id, String paymentId, String status) {
            chargebacks.add("{\"id\": \"" + id + "\", \"transaction_id\": \"" + paymentId + "\", \"status\": \""
                    + status + "\"}");
            return this;
        }

        Remote at(String updated) {
            this.updated = updated;
            return this;
        }

        String json() {
            return "{\"id\": \"" + id + "\", \"status\": \"" + status + "\", \"status_detail\": \"" + detail + "\", "
                    + "\"user_id\": \"" + user + "\", \"currency\": \"" + currency + "\", "
                    + "\"external_reference\": \"" + reference + "\", \"total_amount\": \"" + total.toPlainString() + "\", "
                    + "\"total_paid_amount\": \"" + total.toPlainString() + "\", \"checkout_url\": null, "
                    + "\"last_updated_date\": \"" + (updated != null ? updated : stamp()) + "\", "
                    + "\"transactions\": {\"payments\": [" + String.join(",", payments) + "], \"refunds\": ["
                    + String.join(",", refunds) + "], \"chargebacks\": [" + String.join(",", chargebacks) + "]}}";
        }
    }

    @DynamicPropertySource
    static void mercadoPago(DynamicPropertyRegistry registry) {
        registry.add("app.mercadopago.enabled", () -> "true");
        registry.add("app.mercadopago.mode", () -> "test");
        registry.add("app.mercadopago.test.access-token", () -> TOKEN);
        registry.add("app.mercadopago.test.webhook-secret", () -> SECRET);
        registry.add("app.mercadopago.test.collector-id", () -> COLLECTOR);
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
    @Autowired private com.utn.vinoteca.features.productVariant.repository.ProductVariantRepository variants;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private MercadoPagoOrderRepository checkouts;
    @Autowired private MercadoPagoTransactionRepository transactions;
    @Autowired private MercadoPagoAdjustmentRepository adjustments;
    @Autowired private MercadoPagoWebhookEventRepository events;
    @Autowired private NotificationRepository notifications;
    @Autowired private MercadoPagoOrderProcessor processor;
    @Autowired private MercadoPagoAttemptResolver guard;
    @Autowired private MercadoPagoProperties properties;
    @Autowired private IOrderLifecycleService lifecycle;
    @Autowired private com.utn.vinoteca.features.payment.service.TransferSettingsService settingsService;

    @BeforeEach
    void reset() throws Exception {
        GETS.clear();
        CANCELS.clear();
        AUTHORIZATIONS.clear();
        getStatus = 200;
        settingsService.update(new com.utn.vinoteca.features.payment.dto.TransferSettingsRequestDTO(
                "Titular de Prueba", "Banco de Prueba", "0000000000000000000000", "prueba.alias", "2235580912"), "nadie");
        // Hay personal activo que recibe las alertas.
        adminToken();
    }

    // ------------------------------------------------------------ un pedido con su order lista para pagar

    private record Case(String token, UUID order, String mpId, BigDecimal total, String reference, ProductVariantEntity variant) {
    }

    private Case prepare() throws Exception {
        return prepare(createVariant(10));
    }

    /** Dos unidades de cada presentacion; el caso guarda la primera. */
    private Case prepare(ProductVariantEntity... items) throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = items[0];
        for (ProductVariantEntity item : items) {
            mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"productVariantId\": \"" + item.getExternalId() + "\", \"quantity\": 2}"))
                    .andExpect(status().is2xxSuccessful());
        }
        UUID order = UUID.fromString(JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andReturn().getResponse().getContentAsString(), "$.externalId"));
        mockMvc.perform(post("/api/payments/order/" + order + "/mercadopago/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))).andExpect(status().isOk());

        PaymentEntity payment = payment(order);
        MercadoPagoOrderEntity checkout = checkouts.findByPayment_IdOrderById(payment.getId()).get(0);
        return new Case(token, order, checkout.getMpOrderId(), checkout.getAmount(),
                payment.getExternalId().toString(), variant);
    }

    private static Remote remote(Case c) {
        return new Remote(c.mpId(), c.reference(), c.total());
    }

    private static void publish(Case c, Remote remote) {
        REMOTE.put(c.mpId(), remote.json());
    }

    private Remote paid(Case c) {
        return remote(c).state("processed", "accredited").payment("PAY" + c.mpId(), "processed", "accredited", c.total());
    }

    // ------------------------------------------------------------ envio de avisos

    private static String sign(String secret, String dataId, String requestId, String ts) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(
                    ("id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";").getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private ResultActions notifyOrder(String dataId) throws Exception {
        return notifyOrder(dataId, "order.processed", dataId);
    }

    private ResultActions notifyOrder(String dataId, String action, String bodyId) throws Exception {
        String requestId = UUID.randomUUID().toString();
        String ts = String.valueOf(Instant.now().getEpochSecond());
        return send("ts=" + ts + ",v1=" + sign(SECRET, dataId, requestId, ts), requestId, dataId, "order",
                "{\"action\": \"" + action + "\", \"type\": \"order\", \"data\": {\"id\": \"" + bodyId
                        + "\", \"status\": \"processed\"}}");
    }

    private ResultActions send(String signature, String requestId, String dataId, String type, String body) throws Exception {
        var request = post("/api/payments/mercadopago/webhook").contentType(MediaType.APPLICATION_JSON).content(body);
        if (signature != null) {
            request.header("x-signature", signature);
        }
        if (requestId != null) {
            request.header("x-request-id", requestId);
        }
        if (dataId != null) {
            request.queryParam("data.id", dataId);
        }
        if (type != null) {
            request.queryParam("type", type);
        }
        return mockMvc.perform(request);
    }

    // ------------------------------------------------------------ aprobacion

    @Test
    void aSignedNotice_isVerifiedAgainstMercadoPago_thenTheOrderIsPaid(CapturedOutput output) throws Exception {
        Case c = prepare();
        int stock = currentStock(c.variant());
        publish(c, paid(c));

        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(GETS).containsExactly(c.mpId());
        assertThat(AUTHORIZATIONS).contains("Bearer " + TOKEN);
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        PaymentEntity payment = payment(c.order());
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(payment.getApprovedAt()).isNotNull();
        assertThat(currentStock(c.variant())).isEqualTo(stock);
        assertThat(transactions.findByPayment_IdOrderById(payment.getId())).singleElement().satisfies(t -> {
            assertThat(t.getStatus()).isEqualTo("processed");
            assertThat(t.getPaidAmount()).isEqualByComparingTo(c.total());
            assertThat(t.isRequiresReview()).isFalse();
        });
        assertThat(checkouts.findByMpOrderId(c.mpId()).orElseThrow().getMpStatus()).isEqualTo("processed");
        List<MercadoPagoWebhookEventEntity> recorded = events.findAll().stream()
                .filter(e -> c.mpId().equals(e.getDataId())).toList();
        assertThat(recorded).singleElement().satisfies(e -> {
            assertThat(e.isSignatureValid()).isTrue();
            assertThat(e.getTopic()).isEqualTo("order");
            assertThat(e.getResult()).isEqualTo("PAID");
            assertThat(e.getProcessedAt()).isNotNull();
        });
        assertThat(alerts(c.order())).isEmpty();
        assertThat(output.getAll()).doesNotContain(TOKEN, SECRET);
    }

    @Test
    void repeatingTheSameNotice_changesNothingTheSecondTime() throws Exception {
        Case c = prepare();
        publish(c, paid(c));

        notifyOrder(c.mpId()).andExpect(status().isOk());
        LocalDateTime approvedAt = payment(c.order()).getApprovedAt();
        long confirmations = purchaseNotifications(c.order());

        notifyOrder(c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(c.order()).getApprovedAt()).isEqualTo(approvedAt);
        assertThat(transactions.findByPayment_IdOrderById(payment(c.order()).getId())).hasSize(1);
        assertThat(purchaseNotifications(c.order())).isEqualTo(confirmations);
        assertThat(alerts(c.order())).isEmpty();
    }

    @Test
    void simultaneousNotices_approveOnce() throws Exception {
        Case c = prepare();
        publish(c, paid(c));

        List<CompletableFuture<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            calls.add(CompletableFuture.supplyAsync(() -> {
                try {
                    return notifyOrder(c.mpId()).andReturn().getResponse().getStatus();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }));
        }
        for (CompletableFuture<Integer> call : calls) {
            assertThat(call.get(30, TimeUnit.SECONDS)).isEqualTo(200);
        }

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(transactions.findByPayment_IdOrderById(payment(c.order()).getId())).hasSize(1);
        // Una sola aprobacion: cada integrante del personal tiene un unico aviso de compra confirmada.
        Map<Long, Long> perUser = transaction().execute(s -> notifications.findAll().stream()
                .filter(n -> n.getType() == NotificationType.ORDER_CONFIRMED && n.getOrder() != null
                        && n.getOrder().getExternalId().equals(c.order()))
                .collect(Collectors.groupingBy(n -> n.getUser().getId(), Collectors.counting())));
        assertThat(perUser.values()).isNotEmpty().containsOnly(1L);
        assertThat(alerts(c.order())).isEmpty();
    }

    @Test
    void theNoticeBodyIsNeverTrusted_theOrderStillOpenAtMercadoPagoIsNotPaid() throws Exception {
        Case c = prepare();
        // Mercado Pago dice que sigue abierta; el cuerpo del aviso (firmado) afirma "processed".
        publish(c, remote(c));

        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(transactions.findAll().stream().filter(t -> t.getMpPaymentId().contains(c.mpId()))).isEmpty();
    }

    @Test
    void aReturnUrlOrAnyOtherCallerCannotApproveAnything() throws Exception {
        Case c = prepare();
        publish(c, paid(c));

        // Cliente, administrador y visitante: ninguno aprueba. Solo cuenta el aviso firmado.
        mockMvc.perform(post("/api/payments/order/" + c.order() + "/mercadopago/webhook")
                .header(HttpHeaders.AUTHORIZATION, bearer(adminToken()))).andExpect(status().is4xxClientError());
        send(null, null, c.mpId(), "order", "{}").andExpect(status().isUnauthorized());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(GETS).isEmpty();
    }

    // ------------------------------------------------------------ seguridad de la firma

    @Test
    void invalidSignatures_getNothing_noQuery_noRecord_noChange(CapturedOutput output) throws Exception {
        Case c = prepare();
        publish(c, paid(c));
        long before = events.count();
        String requestId = UUID.randomUUID().toString();
        String now = String.valueOf(Instant.now().getEpochSecond());
        String old = String.valueOf(Instant.now().minusSeconds(3600).getEpochSecond());
        String body = "{\"action\": \"order.processed\", \"type\": \"order\", \"data\": {\"id\": \"" + c.mpId() + "\"}}";

        send(null, requestId, c.mpId(), "order", body).andExpect(status().isUnauthorized());
        send("ts=" + now + ",v1=" + "0".repeat(64), requestId, c.mpId(), "order", body).andExpect(status().isUnauthorized());
        send("ts=" + now + ",v1=" + sign("otro-secreto", c.mpId(), requestId, now), requestId, c.mpId(), "order", body)
                .andExpect(status().isUnauthorized());
        // Firma correcta pero vieja.
        send("ts=" + old + ",v1=" + sign(SECRET, c.mpId(), requestId, old), requestId, c.mpId(), "order", body)
                .andExpect(status().isUnauthorized());
        // Faltan parametros.
        send("ts=" + now + ",v1=" + sign(SECRET, c.mpId(), requestId, now), null, c.mpId(), "order", body)
                .andExpect(status().isUnauthorized());
        send("ts=" + now + ",v1=" + sign(SECRET, c.mpId(), requestId, now), requestId, null, "order", body)
                .andExpect(status().isUnauthorized());
        // Firma de otro identificador.
        send("ts=" + now + ",v1=" + sign(SECRET, "ORDOTRO", requestId, now), requestId, c.mpId(), "order", body)
                .andExpect(status().isUnauthorized());

        assertThat(GETS).isEmpty();
        assertThat(events.count()).isEqualTo(before);
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(output.getAll()).doesNotContain(SECRET, TOKEN);
    }

    @Test
    void anOversizedBody_isRefused_whetherOrNotItIsSigned_andNothingIsRecordedOrQueried() throws Exception {
        Case c = prepare();
        publish(c, paid(c));
        long before = events.count();
        String requestId = UUID.randomUUID().toString();
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String big = "{\"data\": \"" + "x".repeat(64 * 1024) + "\"}";

        send("ts=" + ts + ",v1=" + sign(SECRET, c.mpId(), requestId, ts), requestId, c.mpId(), "order", big)
                .andExpect(status().isContentTooLarge());
        // Sin firma valida ni siquiera se llega a mirar el tamano.
        send("ts=" + ts + ",v1=" + "0".repeat(64), requestId, c.mpId(), "order", big)
                .andExpect(status().isUnauthorized());
        send(null, requestId, c.mpId(), "order", big).andExpect(status().isUnauthorized());

        assertThat(GETS).isEmpty();
        assertThat(events.count()).isEqualTo(before);
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    void aSignedNoticeForAnotherTopicOrWithAnInconsistentBody_isIgnored() throws Exception {
        Case c = prepare();
        publish(c, paid(c));

        String requestId = UUID.randomUUID().toString();
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String signature = "ts=" + ts + ",v1=" + sign(SECRET, c.mpId(), requestId, ts);

        send(signature, requestId, c.mpId(), "payment", "{\"type\": \"payment\"}").andExpect(status().isOk());
        notifyOrder(c.mpId(), "order.processed", "ORDOTRA").andExpect(status().isOk());

        assertThat(GETS).isEmpty();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(events.findAll().stream().filter(e -> c.mpId().equals(e.getDataId())).map(MercadoPagoWebhookEventEntity::getResult))
                .containsExactlyInAnyOrder("IGNORED_TOPIC", "IGNORED_MISMATCH");
    }

    @Test
    void anIdThatCouldAlterThePath_isNeverUsed() throws Exception {
        String evil = "ORD1/cancel";
        String requestId = UUID.randomUUID().toString();
        String ts = String.valueOf(Instant.now().getEpochSecond());

        send("ts=" + ts + ",v1=" + sign(SECRET, evil, requestId, ts), requestId, evil, "order",
                "{\"type\": \"order\", \"data\": {\"id\": \"" + evil + "\"}}").andExpect(status().isOk());

        assertThat(GETS).isEmpty();
        assertThat(CANCELS).isEmpty();
    }

    @Test
    void aNoticeForAnUnknownOrder_isAnsweredOk_andNothingChanges() throws Exception {
        notifyOrder("ORDINVENTADA123").andExpect(status().isOk());

        assertThat(events.findAll().stream().filter(e -> "ORDINVENTADA123".equals(e.getDataId())).map(MercadoPagoWebhookEventEntity::getResult))
                .containsExactly("NOT_FOUND");
    }

    @Test
    void ifMercadoPagoCannotBeAsked_theNoticeIsAnsweredWithAnError_soItIsSentAgain() throws Exception {
        Case c = prepare();
        publish(c, paid(c));
        getStatus = 500;

        notifyOrder(c.mpId()).andExpect(status().isServiceUnavailable());
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);

        getStatus = 200;
        notifyOrder(c.mpId()).andExpect(status().isOk());
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    // ------------------------------------------------------------ validaciones de la order

    @Test
    void anOrderThatDoesNotMatchTheOrder_isNeverApplied_andStaffIsAlertedOnce() throws Exception {
        List<Consumer<Remote>> changes = List.of(
                r -> r.reference = UUID.randomUUID().toString(),
                r -> r.total = r.total.add(BigDecimal.ONE),
                r -> r.currency = "USD",
                r -> r.user = "999999");

        for (Consumer<Remote> change : changes) {
            Case c = prepare();
            Remote remote = paid(c);
            change.accept(remote);
            publish(c, remote);

            notifyOrder(c.mpId()).andExpect(status().isOk());
            notifyOrder(c.mpId()).andExpect(status().isOk());

            assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
            assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
            assertThat(alerts(c.order())).hasSize(1);
        }
    }

    @Test
    void anAmountPaidDifferentFromTheOrder_isNotApplied() throws Exception {
        Case c = prepare();
        publish(c, remote(c).state("processed", "accredited")
                .payment("PAY" + c.mpId(), "processed", "accredited", c.total().subtract(BigDecimal.ONE)));

        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(transactions.findByPayment_IdOrderById(payment(c.order()).getId())).singleElement()
                .satisfies(t -> assertThat(t.isRequiresReview()).isTrue());
        assertThat(alerts(c.order())).hasSize(1);
    }

    // ------------------------------------------------------------ pendientes, rechazados, expirados

    @Test
    void aPaymentInProcess_changesNothing_andKeepsTheOrderAndItsStock() throws Exception {
        Case c = prepare();
        int stock = currentStock(c.variant());
        publish(c, remote(c).state("processing", "in_process")
                .payment("PAY" + c.mpId(), "processing", "in_process", BigDecimal.ZERO));

        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(currentStock(c.variant())).isEqualTo(stock);
        MercadoPagoOrderEntity local = checkouts.findByMpOrderId(c.mpId()).orElseThrow();
        assertThat(local.getMpStatus()).isEqualTo("processing");
        assertThat(local.getProcessingSince()).isNotNull();
    }

    @Test
    void rejectedCancelledOrExpiredOrders_dropTheAttempt_butTheCustomerCanTryAgain() throws Exception {
        for (String[] state : new String[][]{{"failed", "failed"}, {"canceled", "canceled"}, {"failed", "expired"}}) {
            Case c = prepare();
            publish(c, remote(c).state(state[0], state[1]));

            notifyOrder(c.mpId()).andExpect(status().isOk());

            assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
            assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.REJECTED);
            assertThat(checkouts.findByMpOrderId(c.mpId()).orElseThrow().getStatus())
                    .isEqualTo(MercadoPagoOrderStatus.SUPERSEDED);

            mockMvc.perform(post("/api/payments/order/" + c.order() + "/mercadopago/checkout")
                    .header(HttpHeaders.AUTHORIZATION, bearer(c.token()))).andExpect(status().isOk());
            assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        }
    }

    @Test
    void anOldAnswer_neverUndoesANewerOne() throws Exception {
        Case c = prepare();
        publish(c, paid(c).at("2026-12-10T11:00:00Z"));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        // Una respuesta anterior (mas vieja) llega despues: se ignora.
        publish(c, remote(c).state("processing", "in_process").at("2026-12-10T10:30:00Z"));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(checkouts.findByMpOrderId(c.mpId()).orElseThrow().getMpStatus()).isEqualTo("processed");
        assertThat(events.findAll().stream().filter(e -> c.mpId().equals(e.getDataId())).map(MercadoPagoWebhookEventEntity::getResult))
                .contains("STALE");
    }

    // ------------------------------------------------------------ aprobaciones tardias

    @Test
    void aLateApproval_ofACancelledOrder_doesNotRevive_andAlertsStaff() throws Exception {
        Case c = prepare();
        int stock = currentStock(c.variant());
        // Cancelado antes de este control: hoy no se puede cancelar con la order abierta.
        update(c.order(), o -> o.setStatus(OrderStatus.CANCELLED));
        int afterCancel = currentStock(c.variant());
        assertThat(afterCancel).isEqualTo(stock);
        publish(c, paid(c));

        notifyOrder(c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(payment(c.order()).getPaymentStatus()).isNotEqualTo(PaymentStatus.APPROVED);
        assertThat(currentStock(c.variant())).isEqualTo(afterCancel);
        assertThat(transactions.findByPayment_IdOrderById(payment(c.order()).getId())).singleElement()
                .satisfies(t -> assertThat(t.isRequiresReview()).isTrue());
        assertThat(alerts(c.order())).hasSize(1);
    }

    @Test
    void aLateApproval_ofAnExpiredButStillPendingOrder_isApplied_once() throws Exception {
        Case c = prepare();
        update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
        int stock = currentStock(c.variant());
        publish(c, paid(c));

        notifyOrder(c.mpId()).andExpect(status().isOk());
        long confirmations = purchaseNotifications(c.order());
        notifyOrder(c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(lifecycle.expireIfDue(c.order(), AppTime.now())).isFalse();
        assertThat(currentStock(c.variant())).isEqualTo(stock);
        assertThat(purchaseNotifications(c.order())).isEqualTo(confirmations).isPositive();
        assertThat(alerts(c.order())).isEmpty();
        assertThat(casesOf(c.order())).isEmpty();
    }

    @Test
    void ifTheCustomerSwitchedToTransfer_aMercadoPagoChargeIsNotApplied_butReviewed() throws Exception {
        Case c = prepare();
        // Cambiado antes de este control: hoy no se puede pasar a transferencia con la order abierta.
        transaction().executeWithoutResult(s -> paymentRepository.findByOrder_ExternalId(c.order()).orElseThrow()
                .setPaymentMethod(PaymentMethod.TRANSFER));
        assertThat(payment(c.order()).getPaymentMethod()).isEqualTo(PaymentMethod.TRANSFER);
        publish(c, paid(c));

        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(alerts(c.order())).hasSize(1);

        // La transferencia no se puede confirmar encima de ese cobro; el personal lo acepta como el pago.
        mockMvc.perform(post("/api/payment-management/orders/" + c.order() + "/confirm")
                .header(HttpHeaders.AUTHORIZATION, bearer(adminToken()))).andExpect(status().isConflict());
        int stock = currentStock(c.variant());
        accept(c, adminToken()).andExpect(status().isNoContent());
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(c.order()).getPaymentMethod()).isEqualTo(PaymentMethod.MERCADO_PAGO);
        assertThat(currentStock(c.variant())).isEqualTo(stock);
    }

    // ------------------------------------------------------------ reembolsos y contracargos

    @Test
    void refundsAndChargebacks_areRecordedAndAlerted_butNeverTouchTheOrderOrTheStock() throws Exception {
        Case c = prepare();
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());
        int stock = currentStock(c.variant());

        publish(c, paid(c).state("processed", "partially_refunded").refund("REF1", "PAY" + c.mpId(), "100.00", "processed"));
        notifyOrder(c.mpId(), "order.refunded", c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId(), "order.refunded", c.mpId()).andExpect(status().isOk());
        assertThat(alerts(c.order())).hasSize(1);

        publish(c, paid(c).state("charged_back", "in_process").chargeback("CBK1", "PAY" + c.mpId(), "in_process"));
        notifyOrder(c.mpId(), "order.charged_back", c.mpId()).andExpect(status().isOk());
        publish(c, paid(c).state("charged_back", "settled").chargeback("CBK1", "PAY" + c.mpId(), "settled"));
        notifyOrder(c.mpId(), "order.charged_back", c.mpId()).andExpect(status().isOk());

        assertThat(adjustments.findByPayment_IdOrderById(payment(c.order()).getId()))
                .extracting(a -> a.getKind() + ":" + a.getMpAdjustmentId() + ":" + a.getStatus())
                .containsExactly("REFUND:REF1:processed", "CHARGEBACK:CBK1:settled");
        // Reembolso, contracargo en proceso y contracargo resuelto: tres alertas distintas, ninguna repetida.
        assertThat(alerts(c.order())).hasSize(3);
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(currentStock(c.variant())).isEqualTo(stock);
    }

    @Test
    void aSecondCharge_forAnAlreadyPaidOrder_isFlaggedAsADoublePayment() throws Exception {
        Case c = prepare();
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        publish(c, paid(c).payment("PAYSEGUNDO" + c.mpId(), "processed", "accredited", c.total()));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(alerts(c.order())).hasSize(1);
        assertThat(transactions.findByMpPaymentId("PAYSEGUNDO" + c.mpId()).orElseThrow().isRequiresReview()).isTrue();
    }

    // ------------------------------------------------------------ vencimiento y cancelacion

    @Test
    void anExpiredOrderWithAPaymentInProcess_isNotCancelled_andStaffIsAlertedAt48Hours() throws Exception {
        Case c = prepare();
        update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
        publish(c, remote(c).state("processing", "in_process")
                .payment("PAY" + c.mpId(), "processing", "in_process", BigDecimal.ZERO));

        assertThat(guard.mayCancel(c.order())).isFalse();
        assertThat(CANCELS).isEmpty();
        assertThat(alerts(c.order())).isEmpty();

        change(c.mpId(), m -> m.setProcessingSince(AppTime.now().minusHours(49)));
        assertThat(processor.process(c.mpId())).isEqualTo(MercadoPagoVerdict.IN_FLIGHT);
        assertThat(alerts(c.order())).hasSize(1);
        assertThat(checkouts.findByMpOrderId(c.mpId()).orElseThrow().getStaffAlertedAt()).isNotNull();

        // Sigue en proceso: ni se cancela ni se repite la alerta.
        change(c.mpId(), m -> m.setUpdatedAt(AppTime.now().minusMinutes(10)));
        assertThat(guard.mayCancel(c.order())).isFalse();
        assertThat(alerts(c.order())).hasSize(1);
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    void anExpiredOrderNeverPaid_isClosedAtMercadoPagoFirst_thenMayBeCancelled() throws Exception {
        Case c = prepare();
        update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
        publish(c, remote(c));

        assertThat(guard.mayCancel(c.order())).isTrue();

        assertThat(CANCELS).containsExactly(c.mpId());
        assertThat(checkouts.findByMpOrderId(c.mpId()).orElseThrow().getMpStatus()).isEqualTo("canceled");
        assertThat(lifecycle.expireIfDue(c.order(), AppTime.now())).isTrue();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void whenTheStateCannotBeConfirmed_theOrderIsNotCancelled() throws Exception {
        Case c = prepare();
        update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
        publish(c, remote(c));

        getStatus = 500;
        assertThat(guard.mayCancel(c.order())).isFalse();
        getStatus = 429;
        assertThat(guard.mayCancel(c.order())).isFalse();

        // Mercado Pago dice que alguien esta pagando justo ahora: la cancelacion se rechaza y se vuelve a consultar.
        getStatus = 200;
        REMOTE.put(c.mpId(), remote(c).state("action_required", "waiting_capture")
                .payment("PAY" + c.mpId(), "action_required", "waiting_capture", BigDecimal.ZERO).json());
        assertThat(guard.mayCancel(c.order())).isFalse();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    void theExpiration_findingALateApproval_appliesItInsteadOfCancelling() throws Exception {
        Case c = prepare();
        update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
        publish(c, paid(c));

        assertThat(guard.mayCancel(c.order())).isFalse();
        assertThat(lifecycle.expireIfDue(c.order(), AppTime.now())).isFalse();

        assertThat(alerts(c.order())).isEmpty();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aProcessingPaymentBlocksTheManualCancellation() throws Exception {
        Case c = prepare();
        publish(c, remote(c).state("processing", "in_process")
                .payment("PAY" + c.mpId(), "processing", "in_process", BigDecimal.ZERO));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        mockMvc.perform(post("/api/orders/" + c.order() + "/cancel").header(HttpHeaders.AUTHORIZATION, bearer(c.token())))
                .andExpect(status().isConflict());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    // ------------------------------------------------------------ cobros despues del vencimiento o la cancelacion

    @Test
    void aChargeAfterTheCancellation_isRecorded_shownToStaff_andNeverRevivesTheOrderByItself() throws Exception {
        Case c = prepare();
        int reserved = currentStock(c.variant());
        expireAsClosedAtMercadoPago(c);
        assertThat(currentStock(c.variant())).isEqualTo(reserved + 2);
        publish(c, paid(c));

        notifyOrder(c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(currentStock(c.variant())).isEqualTo(reserved + 2);
        assertThat(alerts(c.order())).hasSize(1);
        assertThat(casesOf(c.order())).singleElement().satisfies(found -> {
            assertThat(found.get("paymentId")).isEqualTo("PAY" + c.mpId());
            assertThat(found.get("canAccept")).isEqualTo(true);
            assertThat(found.get("stockAvailable")).isEqualTo(true);
            assertThat((String) found.get("reason")).contains("cancelado");
        });
        mockMvc.perform(get("/api/payment-management/bell").header(HttpHeaders.AUTHORIZATION, bearer(adminToken())))
                .andExpect(jsonPath("$.cases[?(@.orderId=='" + c.order() + "')]").isNotEmpty());

        // Nada mas se puede hacer con el pedido, y el cliente no ve ni resuelve casos.
        mockMvc.perform(post("/api/payments/order/" + c.order() + "/mercadopago/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(c.token()))).andExpect(status().isConflict());
        mockMvc.perform(post("/api/payments/pay").header(HttpHeaders.AUTHORIZATION, bearer(c.token()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + c.order() + "\", \"paymentMethod\": \"TRANSFER\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/payment-management/mercadopago-cases")
                .header(HttpHeaders.AUTHORIZATION, bearer(c.token()))).andExpect(status().isForbidden());
        accept(c, c.token()).andExpect(status().isForbidden());
    }

    @Test
    void staffAcceptsALateCharge_reservingTheStockAgain_onlyOnce() throws Exception {
        Case c = prepare();
        int reserved = currentStock(c.variant());
        expireAsClosedAtMercadoPago(c);
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        accept(c, adminToken()).andExpect(status().isNoContent());

        OrderEntity order = stored(c.order());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(order.getCancellationReason()).isNull();
        assertThat(order.getCancelledAt()).isNull();
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(currentStock(c.variant())).isEqualTo(reserved);
        assertThat(casesOf(c.order())).isEmpty();
        mockMvc.perform(get("/api/payment-management/orders/" + c.order())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken())))
                .andExpect(jsonPath("$.reviews[0].decision").value("CONFIRMED"));

        // Ni un segundo clic ni el mismo aviso otra vez cambian algo.
        accept(c, adminToken()).andExpect(status().isConflict());
        notifyOrder(c.mpId()).andExpect(status().isOk());
        assertThat(currentStock(c.variant())).isEqualTo(reserved);
        assertThat(casesOf(c.order())).isEmpty();
    }

    @Test
    void withoutStock_theCaseStaysInReview_andNothingIsReserved() throws Exception {
        ProductVariantEntity plenty = createVariant(10);
        ProductVariantEntity scarce = createVariant(10);
        Case c = prepare(plenty, scarce);
        expireAsClosedAtMercadoPago(c);
        setStock(scarce, 1);
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(casesOf(c.order())).singleElement()
                .satisfies(found -> assertThat(found.get("stockAvailable")).isEqualTo(false));
        accept(c, adminToken()).andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("stock")));

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(payment(c.order()).getPaymentStatus()).isNotEqualTo(PaymentStatus.APPROVED);
        assertThat(currentStock(plenty)).isEqualTo(10);
        assertThat(currentStock(scarce)).isEqualTo(1);
        assertThat(casesOf(c.order())).hasSize(1);

        setStock(scarce, 2);
        accept(c, adminToken()).andExpect(status().isNoContent());
        assertThat(currentStock(scarce)).isZero();
        assertThat(currentStock(plenty)).isEqualTo(8);
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aRefundAtMercadoPago_closesTheCase_onlyWhenMercadoPagoConfirmsIt() throws Exception {
        Case c = prepare();
        expireAsClosedAtMercadoPago(c);
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        verify(c).andExpect(status().isNoContent());
        assertThat(casesOf(c.order())).hasSize(1);

        getStatus = 500;
        verify(c).andExpect(status().isBadGateway());
        accept(c, adminToken()).andExpect(status().isBadGateway());
        assertThat(casesOf(c.order())).hasSize(1);

        getStatus = 200;
        publish(c, remote(c).state("refunded", "refunded")
                .payment("PAY" + c.mpId(), "refunded", "refunded", c.total()));
        accept(c, adminToken()).andExpect(status().isConflict());

        assertThat(casesOf(c.order())).isEmpty();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void aDuplicateCharge_isListedToBeReturned_andNeverAccepted() throws Exception {
        Case c = prepare();
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());
        publish(c, paid(c).payment("PAYSEGUNDO" + c.mpId(), "processed", "accredited", c.total()));
        notifyOrder(c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(casesOf(c.order())).singleElement().satisfies(found -> {
            assertThat(found.get("paymentId")).isEqualTo("PAYSEGUNDO" + c.mpId());
            assertThat(found.get("canAccept")).isEqualTo(false);
        });
        assertThat(transactions.findByMpPaymentId("PAY" + c.mpId()).orElseThrow().isRequiresReview()).isFalse();
        accept(c, "PAYSEGUNDO" + c.mpId(), adminToken()).andExpect(status().isConflict());

        publish(c, paid(c).payment("PAYSEGUNDO" + c.mpId(), "refunded", "refunded", c.total()));
        verify(c, "PAYSEGUNDO" + c.mpId()).andExpect(status().isNoContent());

        assertThat(casesOf(c.order())).isEmpty();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aWrongAmountOrCurrency_isNeverApplied_isListed_andARefundReleasesTheOrder() throws Exception {
        for (String problem : List.of("moneda", "importe", "cobrado")) {
            Case c = prepare();
            update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
            publish(c, wrong(c, problem, "processed", "accredited"));

            notifyOrder(c.mpId()).andExpect(status().isOk());
            notifyOrder(c.mpId()).andExpect(status().isOk());

            assertThat(stored(c.order()).getStatus()).as(problem).isEqualTo(OrderStatus.PENDING_PAYMENT);
            assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
            assertThat(alerts(c.order())).hasSize(1);
            assertThat(casesOf(c.order())).as(problem).singleElement()
                    .satisfies(found -> assertThat(found.get("canAccept")).isEqualTo(false));
            accept(c, adminToken()).andExpect(status().isConflict());
            assertThat(guard.mayCancel(c.order())).isFalse();

            publish(c, wrong(c, problem, "refunded", "refunded"));
            verify(c).andExpect(status().isNoContent());

            assertThat(casesOf(c.order())).as(problem).isEmpty();
            assertThat(guard.mayCancel(c.order())).as(problem).isTrue();
            assertThat(lifecycle.expireIfDue(c.order(), AppTime.now())).isTrue();
        }
    }

    @Test
    void theExpirationAndTheApproval_atTheSameTime_alwaysEndInAPaidOrder() throws Exception {
        for (int round = 0; round < 6; round++) {
            Case c = prepare();
            update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
            int stock = currentStock(c.variant());
            publish(c, paid(c));

            var approval = java.util.concurrent.CompletableFuture.supplyAsync(() -> processor.process(c.mpId()));
            var expiration = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> guard.mayCancel(c.order()) && lifecycle.expireIfDue(c.order(), AppTime.now()));
            var lockedExpiration = java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> lifecycle.expireIfDue(c.order(), AppTime.now()));

            assertThat(approval.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(MercadoPagoVerdict.PAID);
            assertThat(expiration.get(30, java.util.concurrent.TimeUnit.SECONDS)).isFalse();
            assertThat(lockedExpiration.get(30, java.util.concurrent.TimeUnit.SECONDS)).isFalse();
            assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(currentStock(c.variant())).isEqualTo(stock);
        }
    }

    @Test
    void twoPeopleAcceptingAtOnce_reserveTheStockOnce() throws Exception {
        Case c = prepare();
        int reserved = currentStock(c.variant());
        expireAsClosedAtMercadoPago(c);
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());
        String admin = adminToken();

        var calls = java.util.stream.IntStream.range(0, 2)
                .mapToObj(i -> java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        return accept(c, admin).andReturn().getResponse().getStatus();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                })).toList();
        for (var call : calls) {
            assertThat(call.get(30, java.util.concurrent.TimeUnit.SECONDS)).isIn(204, 409);
        }

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(currentStock(c.variant())).isEqualTo(reserved);
    }

    // ------------------------------------------------------------ lo que ve el cliente con un cobro en revision

    @Test
    void theCustomerIsTold_thatTheChargeIsUnderReview_untilItIsResolved() throws Exception {
        Case c = prepare();
        assertThat(review(c)).isNull();
        expireAsClosedAtMercadoPago(c);
        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(review(c)).isEqualTo("RECEIVED");
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        mockMvc.perform(get("/api/orders/user").header(HttpHeaders.AUTHORIZATION, bearer(c.token())))
                .andExpect(jsonPath("$.content[0].paymentReview").value("RECEIVED"));
        mockMvc.perform(get("/api/orders/admin/" + c.order()).header(HttpHeaders.AUTHORIZATION, bearer(adminToken())))
                .andExpect(jsonPath("$.paymentReview").value("RECEIVED"));
        // Un solo aviso, aunque el webhook llegue varias veces.
        assertThat(reviewNotifications(c.order())).singleElement().asString()
                .contains("Recibimos un pago").contains("No vuelvas a pagarlo");

        accept(c, adminToken()).andExpect(status().isNoContent());

        assertThat(review(c)).isNull();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void aWrongReferenceOrAccount_isListedForStaff_neverAccepted_andBlocksAnotherPayment() throws Exception {
        java.util.Map<String, Consumer<Remote>> problems = java.util.Map.of(
                "referencia", r -> r.reference = UUID.randomUUID().toString(),
                "cuenta", r -> r.user = "999999");

        for (var problem : problems.entrySet()) {
            Case c = prepare();
            Remote remote = paid(c);
            problem.getValue().accept(remote);
            publish(c, remote);

            notifyOrder(c.mpId()).andExpect(status().isOk());
            notifyOrder(c.mpId()).andExpect(status().isOk());

            assertThat(casesOf(c.order())).as(problem.getKey()).singleElement().satisfies(found -> {
                assertThat(found.get("canAccept")).isEqualTo(false);
                assertThat((String) found.get("reason")).contains(problem.getKey());
                assertThat((String) found.get("resolution")).contains("no está validado");
                assertThat(found.get("customerEmail")).isNotNull();
                assertThat(new BigDecimal(found.get("chargedAmount").toString())).isEqualByComparingTo(c.total());
                assertThat(new BigDecimal(found.get("orderTotal").toString())).isEqualByComparingTo(c.total());
            });
            assertThat(review(c)).as(problem.getKey()).isEqualTo("VERIFYING");
            assertThat(reviewNotifications(c.order())).singleElement().asString().contains("verificando");
            assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
            assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
            accept(c, adminToken()).andExpect(status().isConflict());
            mockMvc.perform(post("/api/payments/order/" + c.order() + "/mercadopago/checkout")
                    .header(HttpHeaders.AUTHORIZATION, bearer(c.token()))).andExpect(status().isConflict());
            mockMvc.perform(post("/api/payments/pay").header(HttpHeaders.AUTHORIZATION, bearer(c.token()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"orderId\": \"" + c.order() + "\", \"paymentMethod\": \"TRANSFER\"}"))
                    .andExpect(status().isConflict());

            // Devuelto desde Mercado Pago: la consulta lo confirma y el pedido queda libre.
            Remote refunded = remote(c).state("refunded", "refunded")
                    .payment("PAY" + c.mpId(), "refunded", "refunded", c.total());
            problem.getValue().accept(refunded);
            publish(c, refunded);
            verify(c).andExpect(status().isNoContent());

            assertThat(casesOf(c.order())).as(problem.getKey()).isEmpty();
            assertThat(review(c)).isNull();
            assertThat(guard.mayCancel(c.order())).isTrue();
        }
    }

    @Test
    void aMismatchThatLaterMatches_isAppliedAndLeavesNoCaseBehind() throws Exception {
        Case c = prepare();
        Remote wrong = paid(c);
        wrong.user = "999999";
        publish(c, wrong);
        notifyOrder(c.mpId()).andExpect(status().isOk());
        assertThat(casesOf(c.order())).hasSize(1);

        publish(c, paid(c));
        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(casesOf(c.order())).isEmpty();
        assertThat(review(c)).isNull();
    }

    @Test
    void aPartiallyRefundedCharge_cannotBeAccepted_andNeedsTheRestReturned() throws Exception {
        for (boolean detailOnly : new boolean[] {false, true}) {
            Case c = prepare();
            expireAsClosedAtMercadoPago(c);
            int released = currentStock(c.variant());
            publish(c, paid(c));
            notifyOrder(c.mpId()).andExpect(status().isOk());

            Remote partial = remote(c).state("processed", "partially_refunded")
                    .payment("PAY" + c.mpId(), "processed", "partially_refunded", c.total());
            if (!detailOnly) {
                partial.refund("REF" + c.mpId(), "PAY" + c.mpId(), "1.00", "processed");
            }
            publish(c, partial);
            verify(c).andExpect(status().isNoContent());

            assertThat(casesOf(c.order())).singleElement().satisfies(found -> {
                assertThat(found.get("canAccept")).isEqualTo(false);
                assertThat((String) found.get("reason")).contains("devolución");
                assertThat((String) found.get("resolution")).contains("Devolvé el resto");
            });
            accept(c, adminToken()).andExpect(status().isConflict());
            assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
            assertThat(currentStock(c.variant())).isEqualTo(released);

            publish(c, remote(c).state("refunded", "refunded")
                    .payment("PAY" + c.mpId(), "refunded", "refunded", c.total()));
            verify(c).andExpect(status().isNoContent());
            assertThat(casesOf(c.order())).isEmpty();
        }
    }

    @Test
    void aPendingOrderWhoseChargeArrivesPartiallyRefunded_isNotPaidAutomatically() throws Exception {
        Case c = prepare();
        publish(c, paid(c).refund("REF" + c.mpId(), "PAY" + c.mpId(), "1.00", "processed"));

        notifyOrder(c.mpId()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(review(c)).isEqualTo("RECEIVED");
        assertThat(casesOf(c.order())).singleElement()
                .satisfies(found -> assertThat(found.get("canAccept")).isEqualTo(false));
        accept(c, adminToken()).andExpect(status().isConflict());
    }

    @Test
    void aChargeback_cannotBeAccepted_andAFailedRefundChangesNothing() throws Exception {
        Case disputed = prepare();
        expireAsClosedAtMercadoPago(disputed);
        publish(disputed, paid(disputed).chargeback("CBK" + disputed.mpId(), "PAY" + disputed.mpId(), "in_process"));
        notifyOrder(disputed.mpId()).andExpect(status().isOk());

        assertThat(casesOf(disputed.order())).singleElement().satisfies(found -> {
            assertThat(found.get("canAccept")).isEqualTo(false);
            assertThat((String) found.get("resolution")).contains("contracargo");
        });
        accept(disputed, adminToken()).andExpect(status().isConflict());

        Case failed = prepare();
        expireAsClosedAtMercadoPago(failed);
        publish(failed, paid(failed).refund("REF" + failed.mpId(), "PAY" + failed.mpId(), "1.00", "failed"));
        notifyOrder(failed.mpId()).andExpect(status().isOk());

        assertThat(casesOf(failed.order())).singleElement()
                .satisfies(found -> assertThat(found.get("canAccept")).isEqualTo(true));
        accept(failed, adminToken()).andExpect(status().isNoContent());
        assertThat(stored(failed.order()).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    // ------------------------------------------------------------ actualizacion pedida desde la pantalla

    @Test
    void withoutTheWebhook_theCustomerWaiting_getsTheOrderPaidOnce() throws Exception {
        Case c = prepare();
        int stock = currentStock(c.variant());
        publish(c, paid(c));
        age(c);

        sync(c, c.token()).andExpect(status().isOk()).andExpect(jsonPath("$.inProgress").value(false));
        long confirmations = purchaseNotifications(c.order());
        age(c);
        sync(c, c.token()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        assertThat(currentStock(c.variant())).isEqualTo(stock);
        assertThat(purchaseNotifications(c.order())).isEqualTo(confirmations).isPositive();

        // Intentar pagar de nuevo responde en castellano.
        mockMvc.perform(post("/api/payments/order/" + c.order() + "/mercadopago/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(c.token())))
                .andExpect(status().isConflict())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .string(org.hamcrest.Matchers.containsString("pedido")));
    }

    @Test
    void askingForTheStatus_neverApprovesOrCancels_whatMercadoPagoDoesNotConfirm() throws Exception {
        Case c = prepare();
        publish(c, remote(c).state("created", "created"));
        age(c);
        sync(c, c.token()).andExpect(jsonPath("$.inProgress").value(false));

        publish(c, remote(c).state("processing", "in_process"));
        age(c);
        sync(c, c.token()).andExpect(jsonPath("$.inProgress").value(true));

        publish(c, paid(c));
        getStatus = 500;
        age(c);
        sync(c, c.token()).andExpect(status().isOk());

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(CANCELS).isEmpty();
    }

    @Test
    void onlyTheOwner_canAskForTheStatus_andNotTooOften() throws Exception {
        Case c = prepare();
        publish(c, paid(c));

        sync(c, registerCustomer()).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/order/" + c.order() + "/mercadopago/sync"))
                .andExpect(status().isUnauthorized());
        GETS.clear();
        // Recien creada: no se vuelve a consultar todavia.
        sync(c, c.token()).andExpect(status().isOk());

        assertThat(GETS).isEmpty();
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    private ResultActions sync(Case c, String token) throws Exception {
        return mockMvc.perform(post("/api/payments/order/" + c.order() + "/mercadopago/sync")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private void age(Case c) {
        transaction().executeWithoutResult(s -> checkouts.findByMpOrderId(c.mpId()).orElseThrow()
                .setUpdatedAt(AppTime.now().minusMinutes(1)));
    }

    private String review(Case c) throws Exception {
        String body = mockMvc.perform(get("/api/orders/" + c.order())
                        .header(HttpHeaders.AUTHORIZATION, bearer(c.token())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.paymentReview");
    }

    private List<String> reviewNotifications(UUID order) {
        return transaction().execute(s -> notifications.findAll().stream()
                .filter(n -> n.getType() == NotificationType.ORDER_PREPARING && n.getOrder() != null
                        && n.getOrder().getExternalId().equals(order))
                .map(NotificationEntity::getMessage)
                .toList());
    }

    /** Vence con Mercado Pago confirmando que no hubo cobro: el pedido se cancela y el stock se libera. */
    private void expireAsClosedAtMercadoPago(Case c) {
        update(c.order(), o -> o.setExpiresAt(AppTime.now().minusMinutes(1)));
        publish(c, remote(c).state("failed", "expired"));
        assertThat(guard.mayCancel(c.order())).isTrue();
        assertThat(lifecycle.expireIfDue(c.order(), AppTime.now())).isTrue();
    }

    private static Remote wrong(Case c, String problem, String state, String detail) {
        Remote remote = remote(c).state(state, detail);
        BigDecimal paid = c.total();
        switch (problem) {
            case "moneda" -> remote.currency = "USD";
            case "importe" -> remote.total = c.total().add(BigDecimal.TEN);
            default -> paid = c.total().subtract(BigDecimal.ONE);
        }
        return remote.payment("PAY" + c.mpId(), state, detail, paid);
    }

    private List<java.util.Map<String, Object>> casesOf(UUID order) throws Exception {
        String body = mockMvc.perform(get("/api/payment-management/mercadopago-cases")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$[?(@.orderId=='" + order + "')]");
    }

    private ResultActions accept(Case c, String token) throws Exception {
        return accept(c, "PAY" + c.mpId(), token);
    }

    private ResultActions accept(Case c, String paymentId, String token) throws Exception {
        return mockMvc.perform(post("/api/payment-management/mercadopago-cases/" + paymentId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions verify(Case c) throws Exception {
        return verify(c, "PAY" + c.mpId());
    }

    private ResultActions verify(Case c, String paymentId) throws Exception {
        return mockMvc.perform(post("/api/payment-management/mercadopago-cases/" + paymentId + "/verify")
                .header(HttpHeaders.AUTHORIZATION, bearer(adminToken())));
    }

    private void setStock(ProductVariantEntity variant, int units) {
        transaction().executeWithoutResult(s -> variants.findByExternalId(variant.getExternalId()).orElseThrow()
                .setStock(units));
    }

    // ------------------------------------------------------------ conciliacion

    @Test
    void theReconciliation_recoversALostNotice() throws Exception {
        Case c = prepare();
        publish(c, paid(c));
        MercadoPagoReconciliationScheduler reconciliation =
                new MercadoPagoReconciliationScheduler(properties, checkouts, processor);

        assertThat(reconciliation.run()).isGreaterThanOrEqualTo(1);

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
    }

    @Test
    void theReconciliation_closesAnOpenOrderAtMercadoPago_ofACancelledPurchase() throws Exception {
        Case c = prepare();
        update(c.order(), o -> o.setStatus(OrderStatus.CANCELLED));
        publish(c, remote(c));

        assertThat(processor.process(c.mpId())).isEqualTo(MercadoPagoVerdict.CLOSED);

        assertThat(CANCELS).containsExactly(c.mpId());
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void theReconciliation_doesNothingWithoutTheConfiguration() {
        MercadoPagoProperties incomplete = new MercadoPagoProperties(true, "test",
                new MercadoPagoProperties.Credentials("", SECRET, COLLECTOR, "", "https://example.test/r", "MLA",
                        List.of("www.mercadopago.com.ar")), null, null, null, null, null);

        assertThat(new MercadoPagoReconciliationScheduler(incomplete, checkouts, processor).run()).isZero();
        assertThat(GETS).isEmpty();
    }

    // ------------------------------------------------------------ ayudas

    private OrderEntity stored(UUID order) {
        return transaction().execute(s -> orderRepository.findByExternalId(order).orElseThrow());
    }

    private void update(UUID order, Consumer<OrderEntity> change) {
        transaction().executeWithoutResult(s -> change.accept(orderRepository.findByExternalId(order).orElseThrow()));
    }

    private void change(String mpId, Consumer<MercadoPagoOrderEntity> change) {
        transaction().executeWithoutResult(s -> change.accept(checkouts.findByMpOrderId(mpId).orElseThrow()));
    }

    private PaymentEntity payment(UUID order) {
        return paymentRepository.findByOrder_ExternalId(order).orElseThrow();
    }

    /** Alertas internas distintas del pedido (cada una se guarda para todo el personal). */
    private List<Integer> alerts(UUID order) {
        return transaction().execute(s -> notifications.findAll().stream()
                .filter(n -> n.getType() == NotificationType.PAYMENT_ALERT && n.getOrder() != null
                        && n.getOrder().getExternalId().equals(order))
                .map(NotificationEntity::getEventSeq).distinct().toList());
    }

    private long purchaseNotifications(UUID order) {
        return transaction().execute(s -> notifications.findAll().stream()
                .filter(n -> n.getOrder() != null && n.getOrder().getExternalId().equals(order)
                        && (n.getType() == NotificationType.ORDER_CONFIRMED || n.getType() == NotificationType.PURCHASE_CONFIRMED))
                .count());
    }
}
