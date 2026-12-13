package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.CancellationReason;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.order.scheduler.OrderExpirationScheduler;
import com.utn.vinoteca.features.order.service.IOrderLifecycleService;
import com.utn.vinoteca.features.payment.dto.PaymentRequestDTO;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptResolver;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderEntity;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderRepository;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderStatus;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.payment.service.IPaymentService;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.integration.MercadoPagoWebhookIntegrationTest.Remote;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Pagos dobles: con un intento de Mercado Pago sin resolver no se cambia de medio, no se crea otra order y no se cancela
 * ni vence el pedido. Mercado Pago es un servidor local: nada sale de la maquina.
 */
class MercadoPagoDoublePaymentIntegrationTest extends AbstractHttpIntegrationTest {

    private static final HttpServer STUB = start();
    /** Las orders "en Mercado Pago": id -> respuesta de GET. */
    private static final Map<String, String> REMOTE = new ConcurrentHashMap<>();
    /** "CREATE id", "GET id" y "CANCEL id", en el orden en que llegaron. */
    private static final List<String> CALLS = new CopyOnWriteArrayList<>();
    private static final AtomicInteger CREATED = new AtomicInteger();
    private static volatile int getStatus;
    private static volatile int cancelStatus;
    /** Mercado Pago acepta la cancelacion pero la order sigue abierta. */
    private static volatile boolean cancelIgnored;
    private static volatile Runnable beforeCreateReply;
    private static volatile java.util.function.Consumer<String> onCancel;

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/orders", MercadoPagoDoublePaymentIntegrationTest::handle);
            server.createContext("/users/me", exchange -> answer(exchange, 200, "{\"id\": 123456, \"site_id\": \"MLA\", "
                    + "\"tags\": [\"test_user\"], \"test_data\": {\"test_user\": true}}"));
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

        if (method.equals("POST") && path.equals("/v1/orders")) {
            String id = "ORD" + CREATED.incrementAndGet() + UUID.randomUUID().toString().replace("-", "");
            CALLS.add("CREATE " + id);
            if (beforeCreateReply != null) {
                beforeCreateReply.run();
            }
            Remote created = new Remote(id, JsonPath.read(sent, "$.external_reference"),
                    new BigDecimal((String) JsonPath.read(sent, "$.total_amount")));
            REMOTE.put(id, created.json());
            answer(exchange, 201, created.json().replace("\"checkout_url\": null",
                    "\"checkout_url\": \"https://www.mercadopago.com.ar/checkout/v1/redirect?order_id=" + id + "\""));
        } else if (method.equals("POST") && path.endsWith("/cancel")) {
            String id = path.substring("/v1/orders/".length(), path.length() - "/cancel".length());
            CALLS.add("CANCEL " + id);
            if (onCancel != null) {
                onCancel.accept(id);
            }
            String current = REMOTE.get(id);
            if (cancelStatus != 200) {
                answer(exchange, cancelStatus, "{}");
            } else if (cancelIgnored) {
                answer(exchange, 200, current);
            } else if (current.contains("\"status\": \"created\"")) {
                REMOTE.put(id, current.replace("\"status\": \"created\"", "\"status\": \"canceled\"")
                        .replaceAll("\"last_updated_date\": \"[^\"]*\"", "\"last_updated_date\": \"2026-12-12T10:00:00Z\""));
                answer(exchange, 200, REMOTE.get(id));
            } else {
                answer(exchange, 409, "{}");
            }
        } else {
            String id = path.substring("/v1/orders/".length());
            CALLS.add("GET " + id);
            if (getStatus != 200) {
                answer(exchange, getStatus, "{}");
            } else {
                answer(exchange, REMOTE.containsKey(id) ? 200 : 404, REMOTE.getOrDefault(id, "{}"));
            }
        }
    }

    private static void answer(HttpExchange exchange, int code, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @DynamicPropertySource
    static void mercadoPago(DynamicPropertyRegistry registry) {
        registry.add("app.mercadopago.enabled", () -> "true");
        registry.add("app.mercadopago.mode", () -> "test");
        registry.add("app.mercadopago.test.access-token", () -> "token-de-prueba");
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
    @Autowired private MercadoPagoAttemptResolver attempts;
    @Autowired private com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptGate gate;
    @Autowired private IOrderLifecycleService lifecycle;
    @Autowired private IPaymentService payments;
    @Autowired private com.utn.vinoteca.features.payment.service.TransferSettingsService settingsService;

    @BeforeEach
    void reset() {
        CALLS.clear();
        getStatus = 200;
        cancelStatus = 200;
        cancelIgnored = false;
        beforeCreateReply = null;
        onCancel = null;
        settingsService.update(new com.utn.vinoteca.features.payment.dto.TransferSettingsRequestDTO(
                "Titular de Prueba", "Banco de Prueba", "0000000000000000000000", "prueba.alias", "2235580912"), "nadie");
    }

    /** Un pedido pendiente con su order abierta en Mercado Pago. */
    private record Case(String token, String email, UUID order, String mpId, BigDecimal total, String reference,
                        ProductVariantEntity variant) {
    }

    // ------------------------------------------------------------ 1. aprobado

    @Test
    void anApprovedPayment_blocksTransfer_cancellationAndNewOrders_evenBeforeAnyNotice() throws Exception {
        for (String action : List.of("transfer", "cancel", "adminCancel", "checkout")) {
            Case c = prepare();
            int stock = currentStock(c.variant());
            publish(c, paid(c));
            CALLS.clear();

            act(c, action).andExpect(statusIs(409));

            // La consulta ademas aprueba el pago, con los controles de siempre.
            assertThat(stored(c.order()).getStatus()).as(action).isEqualTo(OrderStatus.PAID);
            assertThat(payment(c.order()).getPaymentMethod()).isEqualTo(PaymentMethod.MERCADO_PAGO);
            assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
            assertThat(currentStock(c.variant())).isEqualTo(stock);
            assertThat(CALLS).containsExactly("GET " + c.mpId());

            // Repetirlo sobre el pedido ya pagado tampoco cambia nada, y ni siquiera consulta.
            act(c, action).andExpect(statusIs(409));
            assertThat(CALLS).hasSize(1);
        }
    }

    // ------------------------------------------------------------ 2. en proceso

    @Test
    void aPaymentInProcess_blocksTransfer_cancellationAndNewOrders() throws Exception {
        Case c = prepare();
        publish(c, processing(c));
        CALLS.clear();

        for (String action : List.of("transfer", "cancel", "adminCancel", "checkout")) {
            act(c, action).andExpect(statusIs(409));
        }

        assertUntouched(c);
        assertThat(CALLS).allMatch(call -> call.equals("GET " + c.mpId()));
    }

    // ------------------------------------------------------------ 3. inaccesible

    @Test
    void ifMercadoPagoCannotBeAsked_nothingChanges() throws Exception {
        Case c = prepare();
        publish(c, remote(c));

        for (int failure : new int[]{500, 429, 401, 404}) {
            getStatus = failure;
            for (String action : List.of("transfer", "cancel", "adminCancel", "checkout")) {
                act(c, action).andExpect(statusIs(409));
            }
            assertThat(attempts.mayCancel(c.order())).as("GET %s", failure).isFalse();
        }

        assertUntouched(c);
        assertThat(CALLS).noneMatch(call -> call.startsWith("CANCEL"));
    }

    // ------------------------------------------------------------ 4. orden abierta

    @Test
    void anOpenOrder_isCancelledAtMercadoPago_beforeSwitchingToTransfer() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        CALLS.clear();

        act(c, "transfer").andExpect(statusIs(200));

        assertThat(CALLS).containsExactly("GET " + c.mpId(), "CANCEL " + c.mpId(), "GET " + c.mpId());
        assertThat(payment(c.order()).getPaymentMethod()).isEqualTo(PaymentMethod.TRANSFER);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(attempt(c).getMpStatus()).isEqualTo("canceled");
    }

    @Test
    void anOpenOrder_isCancelledAtMercadoPago_beforeCancellingTheOrder() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        int stock = currentStock(c.variant());

        act(c, "cancel").andExpect(statusIs(204));

        assertThat(CALLS).contains("CANCEL " + c.mpId());
        assertThat(attempt(c).getMpStatus()).isEqualTo("canceled");
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(currentStock(c.variant())).isEqualTo(stock + 2);
    }

    @Test
    void theSameOpenOrder_isReused_butReplacingItCancelsItFirst() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        CALLS.clear();

        act(c, "checkout").andExpect(statusIs(200));
        assertThat(CALLS).containsExactly("GET " + c.mpId());

        // Cambia el plazo: hace falta otra order.
        update(c.order(), o -> o.setExpiresAt(o.getExpiresAt().plusHours(1)));
        CALLS.clear();
        act(c, "checkout").andExpect(statusIs(200));

        assertThat(CALLS).hasSize(4);
        assertThat(CALLS.subList(0, 3)).containsExactly("GET " + c.mpId(), "CANCEL " + c.mpId(), "GET " + c.mpId());
        assertThat(CALLS.get(3)).startsWith("CREATE ");
        assertThat(openAtMercadoPago(c)).isEqualTo(1);
    }

    @Test
    void anAcceptedCancellationThatLeavesTheOrderOpen_isNotEnough() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        cancelIgnored = true;

        act(c, "transfer").andExpect(statusIs(409));
        act(c, "cancel").andExpect(statusIs(409));

        assertUntouched(c);
    }

    // ------------------------------------------------------------ 5. 409 al cancelar

    @Test
    void aConflictWhenCancellingAtMercadoPago_keepsTheOrderBlocked() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        cancelStatus = 409;
        update(c.order(), o -> o.setExpiresAt(o.getExpiresAt().plusHours(1)));
        CALLS.clear();

        for (String action : List.of("transfer", "cancel", "adminCancel", "checkout")) {
            act(c, action).andExpect(statusIs(409));
        }
        assertThat(attempts.mayCancel(c.order())).isFalse();

        assertUntouched(c);
        assertThat(CALLS).noneMatch(call -> call.startsWith("CREATE"));
    }

    @Test
    void aPaymentThatArrivesWhileCancelling_isApproved_andNothingElseChanges() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        cancelStatus = 409;
        onCancel = id -> publish(c, paid(c));

        act(c, "transfer").andExpect(statusIs(409));

        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment(c.order()).getPaymentMethod()).isEqualTo(PaymentMethod.MERCADO_PAGO);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
    }

    // ------------------------------------------------------------ 6. cerrada sin cobro

    @Test
    void aClosedOrderWithoutCharge_allowsANewAttempt() throws Exception {
        for (String state : List.of("failed", "canceled", "expired")) {
            Case toTransfer = prepare();
            publish(toTransfer, remote(toTransfer).state(state, state));
            CALLS.clear();
            act(toTransfer, "transfer").andExpect(statusIs(200));
            assertThat(payment(toTransfer.order()).getPaymentMethod()).isEqualTo(PaymentMethod.TRANSFER);
            assertThat(CALLS).as(state).containsExactly("GET " + toTransfer.mpId());

            Case toMercadoPago = prepare();
            publish(toMercadoPago, remote(toMercadoPago).state(state, state));
            CALLS.clear();
            act(toMercadoPago, "checkout").andExpect(statusIs(200));
            assertThat(CALLS).hasSize(2);
            assertThat(CALLS.get(1)).startsWith("CREATE ");
        }
    }

    @Test
    void theLocalDeadlineNeverClosesAnOrderByItself() throws Exception {
        Case c = prepare();
        publish(c, processing(c));
        // Para la tienda el enlace ya vencio.
        change(c, checkout -> checkout.setExpiresAt(checkout.getExpiresAt().minusHours(2)));

        act(c, "transfer").andExpect(statusIs(409));
        act(c, "checkout").andExpect(statusIs(409));

        assertUntouched(c);
    }

    // ------------------------------------------------------------ 7. vencimiento

    @Test
    void theExpiration_neverCancelsAChargedOrPendingPayment() throws Exception {
        Case approved = prepare();
        Case inProcess = prepare();
        Case refused = prepare();
        publish(approved, paid(approved));
        publish(inProcess, processing(inProcess));
        publish(refused, remote(refused));
        for (Case c : List.of(approved, inProcess, refused)) {
            expire(c);
        }
        // Todas las cancelaciones responden 409: la abierta no se puede cerrar.
        cancelStatus = 409;
        int stock = currentStock(approved.variant());

        new OrderExpirationScheduler(orderRepository, lifecycle, attempts).expirePendingOrders();

        // El cobro aprobado fuera de plazo se aplica: el pedido conservaba su stock.
        assertThat(stored(approved.order()).getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(lifecycle.expireIfDue(approved.order(), AppTime.now())).isFalse();
        for (Case c : List.of(inProcess, refused)) {
            assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
            // Aun llamado directamente, con el pedido bloqueado se vuelve a comprobar.
            assertThat(lifecycle.expireIfDue(c.order(), AppTime.now())).isFalse();
        }
        assertThat(currentStock(approved.variant())).isEqualTo(stock);
    }

    @Test
    void theExpiration_cancelsOnlyAfterMercadoPagoConfirmsThereIsNoCharge() throws Exception {
        Case open = prepare();
        Case rejected = prepare();
        publish(open, remote(open));
        publish(rejected, remote(rejected).state("failed", "failed"));
        expire(open);
        expire(rejected);

        new OrderExpirationScheduler(orderRepository, lifecycle, attempts).expirePendingOrders();

        assertThat(stored(open.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(attempt(open).getMpStatus()).isEqualTo("canceled");
        assertThat(stored(rejected.order()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    // ------------------------------------------------------------ 8. simultaneidad

    @Test
    void simultaneousReplacements_leaveASingleOrderThatCanBePaid() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        update(c.order(), o -> o.setExpiresAt(o.getExpiresAt().plusHours(1)));
        CALLS.clear();

        List<CompletableFuture<Integer>> calls = java.util.stream.IntStream.range(0, 4)
                .mapToObj(i -> async(c, "checkout")).toList();
        for (CompletableFuture<Integer> call : calls) {
            assertThat(call.get(30, TimeUnit.SECONDS)).isIn(200, 409);
        }

        assertThat(CALLS.stream().filter(call -> call.startsWith("CREATE"))).hasSizeLessThanOrEqualTo(1);
        assertThat(openAtMercadoPago(c)).isLessThanOrEqualTo(1);
        assertThat(statuses(c).stream().filter(s -> s == MercadoPagoOrderStatus.READY)).hasSizeLessThanOrEqualTo(1);
    }

    @Test
    void switchingAndCheckingOutAtOnce_neverLeavesAPayableOrderNextToATransfer() throws Exception {
        for (int round = 0; round < 6; round++) {
            Case c = prepare();
            publish(c, remote(c));
            if (round % 2 == 0) {
                update(c.order(), o -> o.setExpiresAt(o.getExpiresAt().plusHours(1)));
            }

            CompletableFuture<Integer> transfer = async(c, "transfer");
            CompletableFuture<Integer> checkout = async(c, "checkout");
            assertThat(transfer.get(30, TimeUnit.SECONDS)).isIn(200, 409);
            assertThat(checkout.get(30, TimeUnit.SECONDS)).isIn(200, 409);

            if (payment(c.order()).getPaymentMethod() == PaymentMethod.TRANSFER) {
                assertThat(openAtMercadoPago(c)).as("vuelta %s", round).isZero();
            } else {
                assertThat(openAtMercadoPago(c)).as("vuelta %s", round).isLessThanOrEqualTo(1);
            }
        }
    }

    @Test
    void whileAnOrderIsBeingCreated_nothingElseCanChange() throws Exception {
        String email = "comprador-" + shortId() + "@test.com";
        String token = registerCustomer(email);
        UUID order = order(token, createVariant(10));
        CountDownLatch asking = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        beforeCreateReply = () -> {
            asking.countDown();
            await(release);
        };
        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> statusOf(() -> checkout(token, order)));
        assertThat(asking.await(5, TimeUnit.SECONDS)).isTrue();

        pay(token, order).andExpect(statusIs(409));
        cancel(token, order).andExpect(statusIs(409));
        checkout(token, order).andExpect(statusIs(409));
        release.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(CALLS.stream().filter(call -> call.startsWith("CREATE"))).hasSize(1);
        assertThat(stored(order).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
    }

    @Test
    void aLinkNeverCheckedYet_canBeHandedOutAgain_butStillBlocksEverythingElse() throws Exception {
        Case c = prepare();

        // Es lo que ve el segundo de dos clics: el enlace ya existe y nadie consulto todavia su estado.
        transaction().executeWithoutResult(s -> gate.requireResolved(c.order(), checkout -> true));
        assertThatThrownBy(() -> transaction().executeWithoutResult(s -> gate.requireResolved(c.order())))
                .isInstanceOf(BusinessRuleException.class);
    }

    // ------------------------------------------------------------ 9. aprobacion contra cambio de medio

    @Test
    void anApprovalRacingWithASwitch_alwaysWins() throws Exception {
        for (int round = 0; round < 5; round++) {
            Case c = prepare();
            publish(c, paid(c));

            CompletableFuture<Integer> transfer = async(c, "transfer");
            CompletableFuture<Boolean> approval = CompletableFuture.supplyAsync(() -> attempts.mayCancel(c.order()));

            assertThat(transfer.get(30, TimeUnit.SECONDS)).isEqualTo(409);
            assertThat(approval.get(30, TimeUnit.SECONDS)).isFalse();
            assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PAID);
            assertThat(payment(c.order()).getPaymentMethod()).isEqualTo(PaymentMethod.MERCADO_PAGO);
            assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        }
    }

    @Test
    void withoutAskingMercadoPagoFirst_theLockedServicesStillRefuse() throws Exception {
        Case c = prepare();
        PaymentRequestDTO request = new PaymentRequestDTO();
        request.setOrderId(c.order());
        request.setPaymentMethod(PaymentMethod.TRANSFER);

        assertThatThrownBy(() -> payments.pay(request, c.email(), false)).isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> lifecycle.cancelPendingOrder(c.order(), CancellationReason.USER_CANCELLED, null))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> lifecycle.cancelPendingOrder(c.order(), CancellationReason.ADMIN_CANCELLED, null))
                .isInstanceOf(BusinessRuleException.class);

        assertUntouched(c);
    }

    // ------------------------------------------------------------ permisos

    @Test
    void anotherCustomer_cannotMakeTheStoreTouchTheAttempts() throws Exception {
        Case c = prepare();
        publish(c, remote(c));
        String stranger = registerCustomer();
        CALLS.clear();

        pay(stranger, c.order()).andExpect(statusIs(403));
        cancel(stranger, c.order()).andExpect(statusIs(403));
        checkout(stranger, c.order()).andExpect(statusIs(403));

        assertThat(CALLS).isEmpty();
        assertUntouched(c);
    }

    // ------------------------------------------------------------ ayudas

    private Case prepare() throws Exception {
        String email = "comprador-" + shortId() + "@test.com";
        String token = registerCustomer(email);
        ProductVariantEntity variant = createVariant(10);
        UUID order = order(token, variant);
        checkout(token, order).andExpect(statusIs(200));

        MercadoPagoOrderEntity checkout = checkouts.findByPayment_IdOrderById(payment(order).getId()).get(0);
        return new Case(token, email, order, checkout.getMpOrderId(), checkout.getAmount(),
                payment(order).getExternalId().toString(), variant);
    }

    private UUID order(String token, ProductVariantEntity variant) throws Exception {
        mockMvc.perform(post("/api/carts/items").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 2}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is2xxSuccessful());
        return UUID.fromString(JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andReturn().getResponse().getContentAsString(), "$.externalId"));
    }

    private static Remote remote(Case c) {
        return new Remote(c.mpId(), c.reference(), c.total());
    }

    private static Remote paid(Case c) {
        return remote(c).state("processed", "accredited").payment("PAY" + c.mpId(), "processed", "accredited", c.total());
    }

    private static Remote processing(Case c) {
        return remote(c).state("processing", "in_process")
                .payment("PAY" + c.mpId(), "processing", "in_process", BigDecimal.ZERO);
    }

    private static void publish(Case c, Remote remote) {
        REMOTE.put(c.mpId(), remote.json());
    }

    /** Orders de este pedido que en Mercado Pago todavia se pueden pagar. */
    private long openAtMercadoPago(Case c) {
        return REMOTE.values().stream()
                .filter(json -> json.contains("\"external_reference\": \"" + c.reference() + "\""))
                .filter(json -> json.contains("\"status\": \"created\""))
                .count();
    }

    private ResultActions act(Case c, String action) throws Exception {
        return switch (action) {
            case "transfer" -> pay(c.token(), c.order());
            case "cancel" -> cancel(c.token(), c.order());
            case "adminCancel" -> cancel(adminToken(), c.order());
            case "checkout" -> checkout(c.token(), c.order());
            default -> throw new IllegalArgumentException(action);
        };
    }

    private interface Call {
        ResultActions run() throws Exception;
    }

    private static int statusOf(Call call) {
        try {
            return call.run().andReturn().getResponse().getStatus();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private CompletableFuture<Integer> async(Case c, String action) {
        return CompletableFuture.supplyAsync(() -> statusOf(() -> act(c, action)));
    }

    private ResultActions checkout(String token, UUID order) throws Exception {
        return mockMvc.perform(post("/api/payments/order/" + order + "/mercadopago/checkout")
                .header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions pay(String token, UUID order) throws Exception {
        return mockMvc.perform(post("/api/payments/pay").header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + order + "\", \"paymentMethod\": \"TRANSFER\"}"));
    }

    private ResultActions cancel(String token, UUID order) throws Exception {
        return mockMvc.perform(post("/api/orders/" + order + "/cancel").header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private static org.springframework.test.web.servlet.ResultMatcher statusIs(int code) {
        return org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().is(code);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void assertUntouched(Case c) {
        assertThat(stored(c.order()).getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(payment(c.order()).getPaymentMethod()).isEqualTo(PaymentMethod.MERCADO_PAGO);
        assertThat(payment(c.order()).getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(statuses(c)).containsExactly(MercadoPagoOrderStatus.READY);
    }

    private void expire(Case c) {
        LocalDateTime past = AppTime.now().minusMinutes(1);
        update(c.order(), o -> o.setExpiresAt(past));
    }

    private MercadoPagoOrderEntity attempt(Case c) {
        return checkouts.findByMpOrderId(c.mpId()).orElseThrow();
    }

    private void change(Case c, java.util.function.Consumer<MercadoPagoOrderEntity> change) {
        transaction().executeWithoutResult(s -> change.accept(attempt(c)));
    }

    private List<MercadoPagoOrderStatus> statuses(Case c) {
        return checkouts.findByPayment_IdOrderById(payment(c.order()).getId()).stream()
                .map(MercadoPagoOrderEntity::getStatus).toList();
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
}
