package com.utn.corralon.features.payment.mercadopago;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import com.utn.corralon.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;

import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.production;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.stubbed;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoTestProperties.test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** El verificador falla cerrado y no deja secretos ni datos personales en el log. */
class MercadoPagoIdentityFailureTest {

    private static final String PERSONAL = "\"email\": \"persona@example.test\", \"first_name\": \"Fulana\", "
            + "\"nickname\": \"APODO-PRIVADO\"";

    private final ListAppender<ILoggingEvent> logged = new ListAppender<>();
    private final Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    private Level previous;
    private HttpServer server;
    private volatile String body;
    private volatile long delayMillis;

    @BeforeEach
    void start() throws IOException {
        previous = root.getLevel();
        root.setLevel(Level.DEBUG);
        logged.start();
        root.addAppender(logged);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/users/me", exchange -> {
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
        root.detachAppender(logged);
        root.setLevel(previous);
    }

    private static void assertClosed(MercadoPagoProperties properties) {
        assertThatThrownBy(new MercadoPagoIdentityVerifier(properties)::requireVerified)
                .isInstanceOfSatisfying(MercadoPagoUnavailableException.class,
                        e -> assertThat(e.getReason()).isEqualTo(Reason.NOT_AVAILABLE));
    }

    private void assertNothingSensitiveWasLogged() {
        assertThat(logged.list).extracting(ILoggingEvent::getFormattedMessage).noneMatch(message ->
                message.contains("token-de-prueba") || message.contains("persona@example.test")
                        || message.contains("Fulana") || message.contains("APODO-PRIVADO"));
    }

    @Test
    void eachMissingRequiredField_leavesItClosed() {
        String id = "\"id\": 123456";
        String site = "\"site_id\": \"MLA\"";
        String tags = "\"tags\": [\"test_user\"]";
        String data = "\"test_data\": {\"test_user\": true}";

        for (String incomplete : new String[]{
                String.join(", ", site, tags, data, PERSONAL),
                String.join(", ", id, tags, data, PERSONAL),
                String.join(", ", id, site, data, PERSONAL),
                String.join(", ", id, site, tags, PERSONAL),
                String.join(", ", id, site, tags, "\"test_data\": {}", PERSONAL)}) {
            body = "{" + incomplete + "}";

            assertClosed(stubbed("test", test(), production(), server.getAddress().getPort()));
        }
        assertNothingSensitiveWasLogged();
        assertThat(logged.list).isNotEmpty();
    }

    @Test
    void anApiThatNeverAnswersInTime_leavesItClosed() {
        body = "{}";
        delayMillis = 1_500;
        MercadoPagoProperties properties = new MercadoPagoProperties(true, "test", test(), null, null,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/users/me",
                Duration.ofMillis(500), Duration.ofMillis(300));

        assertClosed(properties);
        assertNothingSensitiveWasLogged();
    }

    @Test
    void anUnreachableApi_leavesItClosed() {
        MercadoPagoProperties properties = stubbed("test", test(), production(), server.getAddress().getPort());
        server.stop(0);

        assertClosed(properties);
        assertNothingSensitiveWasLogged();
    }

    @Test
    void anAcceptedAccount_logsNothingSensitiveEither() {
        body = "{\"id\": 123456, \"site_id\": \"MLA\", \"tags\": [\"test_user\"], "
                + "\"test_data\": {\"test_user\": true}, " + PERSONAL + "}";

        new MercadoPagoIdentityVerifier(stubbed("test", test(), production(), server.getAddress().getPort()))
                .requireVerified();

        assertNothingSensitiveWasLogged();
    }
}
