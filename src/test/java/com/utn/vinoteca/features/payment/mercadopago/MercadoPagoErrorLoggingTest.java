package com.utn.vinoteca.features.payment.mercadopago;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTestProperties.production;
import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTestProperties.stubbed;
import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTestProperties.test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** El rechazo de una order deja codigos utiles en el log y nada sensible. Datos ficticios. */
class MercadoPagoErrorLoggingTest {

    private static final String REQUEST_ID = "0f8fad5b-d9cb-469f-a165-70867728950e";

    private static final List<String> SENSITIVE = List.of("token-de-prueba", "secreto-de-prueba",
            "APP_USR-1111-222222-abc", "persona@example.test", "Fulana", "Calle Falsa", "4509953566233704",
            "clave=oculta", "Texto libre");

    private final ListAppender<ILoggingEvent> logged = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    private final AtomicInteger posts = new AtomicInteger();
    private Level previous;
    private HttpServer server;
    private volatile int status = 400;
    private volatile String body;
    private volatile String requestId = REQUEST_ID;

    @BeforeEach
    void start() throws IOException {
        previous = root.getLevel();
        root.setLevel(Level.DEBUG);
        logged.start();
        root.addAppender(logged);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/users/me", exchange -> {
            byte[] bytes = ("{\"id\": 123456, \"site_id\": \"MLA\", \"tags\": [\"test_user\"], "
                    + "\"test_data\": {\"test_user\": true}}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.createContext("/v1/orders", exchange -> {
            posts.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("x-request-id", requestId);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        root.detachAppender(logged);
        root.setLevel(previous);
    }

    /** Crea una order contra el servidor local y devuelve la unica linea registrada por el rechazo. */
    private String reject(String response) {
        body = response;
        MercadoPagoProperties properties = stubbed("test", test(), production(), server.getAddress().getPort());
        MercadoPagoClient client = new MercadoPagoClient(properties, new MercadoPagoIdentityVerifier(properties));
        MercadoPagoOrderRequest request = new MercadoPagoOrderRequest(UUID.randomUUID(), "referencia",
                new BigDecimal("3000.00"),
                List.of(new MercadoPagoOrderRequest.Item("codigo", "Vino x 1", new BigDecimal("3000.00"))), "PT50M");

        assertThatThrownBy(() -> client.createOrder(request))
                .isInstanceOfSatisfying(MercadoPagoUnavailableException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.REJECTED));
        assertThat(posts).hasValue(1);

        assertThat(logged.list).extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(message -> SENSITIVE.stream().anyMatch(message::contains));
        List<String> lines = logged.list.stream().map(ILoggingEvent::getFormattedMessage)
                .filter(message -> message.startsWith("Mercado Pago no creo la order")).toList();
        assertThat(lines).hasSize(1);
        return lines.getFirst();
    }

    @Test
    void oneCause() {
        String line = reject("""
                {"errors": [{"code": "unsupported_properties", "message": "Texto libre",
                             "details": ["config.online.auto_return: Texto libre"]}]}""");

        assertThat(line).isEqualTo("Mercado Pago no creo la order: HTTP 400 "
                + "errores=[codigo=unsupported_properties campos=config.online.auto_return] requestId=" + REQUEST_ID);
    }

    @Test
    void severalCauses_inBothFormats() {
        String line = reject("""
                {"error": "bad_request", "message": "Texto libre",
                 "errors": [{"code": "required_properties", "details": ["items[0].unit_price", "payer.email"]},
                            {"code": "property_value", "type": "invalid_request_error", "details": "expiration_time"}],
                 "cause": [{"code": 2006, "field": "total_amount", "description": "Texto libre"},
                           {"code": 3001, "field": "capture_mode"}]}""");

        assertThat(line).contains("tipo=bad_request",
                "codigo=required_properties campos=items[0].unit_price,payer.email",
                "codigo=property_value tipo=invalid_request_error campos=expiration_time",
                "codigo=2006 campos=total_amount", "codigo=3001 campos=capture_mode");
    }

    @Test
    void withoutCause() {
        assertThat(reject("{\"error\": \"bad_request\", \"status\": 400}")).contains("errores=[tipo=bad_request]");
    }

    @Test
    void withoutAnyErrorCode() {
        assertThat(reject("{\"message\": \"Texto libre\"}")).contains("sin codigo de error", REQUEST_ID);
    }

    @Test
    void invalidOrUnexpectedJson() {
        for (String unexpected : List.of("Texto libre <html>", "", "[1, 2]", "null",
                "{\"errors\": \"Texto libre\", \"cause\": 7}", "{\"errors\": [null, 3, [], {\"code\": {}}]}")) {
            posts.set(0);
            logged.list.clear();

            assertThat(reject(unexpected)).startsWith("Mercado Pago no creo la order: HTTP 400 ");
        }
    }

    @Test
    void sensitiveValuesInAnyPlace_areNeverLogged() {
        requestId = "APP_USR-1111-222222-abc";

        String line = reject("""
                {"error": "persona@example.test", "message": "Texto libre token-de-prueba",
                 "type": "Calle Falsa 123", "code": "APP_USR-1111-222222-abc",
                 "payer": {"email": "persona@example.test", "first_name": "Fulana"},
                 "errors": [{"code": "4509953566233704",
                             "details": ["payer.email persona@example.test Fulana secreto-de-prueba",
                                         "https://example.test/retorno?clave=oculta"]}],
                 "cause": [{"code": "token-de-prueba", "field": "Calle Falsa", "description": "Fulana"}]}""");

        assertThat(line).isEqualTo("Mercado Pago no creo la order: HTTP 400 errores=[campos=payer.email]");
    }
}
