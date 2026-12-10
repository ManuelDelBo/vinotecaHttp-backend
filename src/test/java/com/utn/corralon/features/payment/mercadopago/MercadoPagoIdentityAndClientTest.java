package com.utn.corralon.features.payment.mercadopago;

import com.sun.net.httpserver.HttpServer;
import com.utn.corralon.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.production;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.stubbed;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Identidad del vendedor y respuestas de Orders API, contra un servidor local. */
class MercadoPagoIdentityAndClientTest {

    private static final String TEST_ACCOUNT = "{\"id\": 123456, \"site_id\": \"MLA\", \"tags\": [\"normal\", "
            + "\"test_user\"], \"test_data\": {\"test_user\": true}}";
    private static final String REAL_ACCOUNT = "{\"id\": 999999, \"site_id\": \"MLA\", \"tags\": [\"normal\"]}";

    private HttpServer server;
    private final List<String> calls = new ArrayList<>();
    private final List<String> tokens = new ArrayList<>();
    private int identityStatus = 200;
    private String identity = TEST_ACCOUNT;
    private String order = "{}";
    private String sent = "";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            calls.add(exchange.getRequestMethod() + " " + path);
            tokens.add(exchange.getRequestHeaders().getFirst("Authorization"));
            boolean me = path.equals("/users/me");
            if ("POST".equals(exchange.getRequestMethod())) {
                sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            }
            byte[] bytes = (me ? identity : order).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(me ? identityStatus : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private MercadoPagoProperties properties(String mode) {
        return stubbed(mode, test(), production(), server.getAddress().getPort());
    }

    private MercadoPagoClient client(MercadoPagoProperties properties) {
        return new MercadoPagoClient(properties, new MercadoPagoIdentityVerifier(properties));
    }

    private static void assertNotAvailable(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(MercadoPagoUnavailableException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.NOT_AVAILABLE));
    }

    @Test
    void theConfiguredTestAccount_isAcceptedOnce_withTheSandboxToken() {
        MercadoPagoIdentityVerifier verifier = new MercadoPagoIdentityVerifier(properties("test"));

        verifier.requireVerified();
        verifier.requireVerified();

        assertThat(calls).containsExactly("GET /users/me");
        assertThat(tokens).containsExactly("Bearer token-de-prueba");
    }

    @Test
    void sandboxRejectsAnythingThatIsNotTheExpectedTestAccount() {
        for (String wrong : new String[]{
                TEST_ACCOUNT.replace("123456", "555555"),
                TEST_ACCOUNT.replace("MLA", "MLB"),
                TEST_ACCOUNT.replace("\"test_user\"]", "\"other\"]"),
                TEST_ACCOUNT.replace("\"test_user\": true", "\"test_user\": false"),
                TEST_ACCOUNT.replace("\"test_user\": true", "\"test_user\": \"true\""),
                "{\"id\": 123456, \"site_id\": \"MLA\", \"tags\": [\"test_user\"]}",
                "{}", "no es json"}) {
            identity = wrong;
            MercadoPagoIdentityVerifier verifier = new MercadoPagoIdentityVerifier(properties("test"));

            assertNotAvailable(verifier::requireVerified);
        }
    }

    @Test
    void anUnreachableOrRefusedIdentity_leavesItUnavailable_withoutAskingAgainRightAway() {
        identityStatus = 401;
        MercadoPagoIdentityVerifier verifier = new MercadoPagoIdentityVerifier(properties("test"));

        assertNotAvailable(verifier::requireVerified);
        assertNotAvailable(verifier::requireVerified);

        assertThat(calls).hasSize(1);
    }

    @Test
    void productionDoesNotAskForATestAccount_butDoesAskForTheConfiguredOne() {
        identity = REAL_ACCOUNT;
        new MercadoPagoIdentityVerifier(properties("production")).requireVerified();
        assertThat(tokens).containsExactly("Bearer token-productivo");

        identity = TEST_ACCOUNT;
        assertNotAvailable(new MercadoPagoIdentityVerifier(properties("production"))::requireVerified);
    }

    @Test
    void aRealTokenPlacedInSandbox_neverReachesTheOrdersApi() {
        identity = REAL_ACCOUNT.replace("999999", "123456");
        MercadoPagoClient client = client(properties("test"));

        assertNotAvailable(() -> client.createOrder(request()));
        assertNotAvailable(() -> client.getOrder("ORD1"));
        assertNotAvailable(() -> client.cancelOrder("ORD1", UUID.randomUUID()));

        assertThat(calls).containsOnly("GET /users/me");
    }

    private static MercadoPagoOrderRequest request() {
        return new MercadoPagoOrderRequest(UUID.randomUUID(), "referencia", new BigDecimal("100.00"), List.of(), "PT30M");
    }

    private static final String CREATED = "{\"id\": \"ORD1\", \"status\": \"created\", \"user_id\": \"123456\", "
            + "\"currency\": \"ARS\", \"external_reference\": \"referencia\", \"total_amount\": \"100.00\", "
            + "\"integration_data\": {\"application_id\": \"77\"}, "
            + "\"checkout_url\": \"https://www.mercadopago.com.ar/checkout/v1/redirect?order_id=ORD1\"}";

    @Test
    void aCompleteMatchingOrder_isAccepted() {
        order = CREATED;

        assertThat(client(properties("test")).createOrder(request()).id()).isEqualTo("ORD1");
    }

    @Test
    void anIncompleteOrForeignCreatedOrder_isRejected() {
        for (String wrong : new String[]{
                CREATED.replace("\"currency\": \"ARS\", ", ""),
                CREATED.replace("ARS", "USD"),
                CREATED.replace("100.00\"", "1.00\""),
                CREATED.replace("\"user_id\": \"123456\"", "\"user_id\": \"1\""),
                CREATED.replace("\"id\": \"ORD1\"", "\"id\": \"ORD/../1\""),
                CREATED.replace("www.mercadopago.com.ar", "sub.mercadopago.com.ar"),
                CREATED.replace("www.mercadopago.com.ar", "www.mercadopago.com.ar:444")}) {
            order = wrong;
            MercadoPagoClient client = client(properties("test"));

            assertThatThrownBy(() -> client.createOrder(request())).isInstanceOf(MercadoPagoUnavailableException.class);
        }
    }

    private MercadoPagoProperties withPayer(String mode, String email) {
        MercadoPagoProperties.Credentials credentials = new MercadoPagoProperties.Credentials("t", "s", "123456", "",
                "https://example.test/retorno", "MLA", List.of("www.mercadopago.com.ar"), email);
        MercadoPagoProperties.Credentials real = new MercadoPagoProperties.Credentials("p", "q", "123456", "",
                "https://example.test/retorno", "MLA", List.of("www.mercadopago.com.ar"), email);
        return stubbed(mode, credentials, real, server.getAddress().getPort());
    }

    @Test
    void theTestPayer_isSentOnlyWhenConfigured() {
        order = CREATED;

        client(properties("test")).createOrder(request());
        assertThat(sent).contains("referencia").doesNotContain("payer");

        client(withPayer("test", "comprador@testuser.com")).createOrder(request());
        assertThat(sent).contains("\"payer\":{\"email\":\"comprador@testuser.com\"}");
    }

    @Test
    void aPayerThatIsNotATestUser_blocksSandbox_andProductionNeverSendsOne() {
        assertThat(withPayer("test", "persona@example.test").problem()).isEqualTo("MERCADOPAGO_PAYER_EMAIL_TEST");
        assertThat(withPayer("test", "comprador@testuser.com").problem()).isNull();

        identity = REAL_ACCOUNT.replace("999999", "123456");
        order = CREATED;
        client(withPayer("production", "comprador@testuser.com")).createOrder(request());

        assertThat(sent).contains("referencia").doesNotContain("payer");
    }

    @Test
    void anOrderFromAnotherApplication_isRejectedWhenOneIsConfigured() {
        order = CREATED;
        MercadoPagoProperties properties = stubbed("test",
                MercadoPagoTestProperties.credentials("t", "s", "123456", "88"), production(),
                server.getAddress().getPort());

        assertThatThrownBy(() -> client(properties).createOrder(request()))
                .isInstanceOf(MercadoPagoUnavailableException.class);
    }

    @Test
    void askingForAnOrderAndGettingAnother_isABadResponse() {
        order = "{\"id\": \"ORD2\"}";
        MercadoPagoClient client = client(properties("test"));

        assertThatThrownBy(() -> client.getOrder("ORD1"))
                .isInstanceOfSatisfying(MercadoPagoUnavailableException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.BAD_RESPONSE));
    }
}
