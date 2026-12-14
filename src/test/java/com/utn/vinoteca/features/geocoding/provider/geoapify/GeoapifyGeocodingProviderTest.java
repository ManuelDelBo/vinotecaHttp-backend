package com.utn.vinoteca.features.geocoding.provider.geoapify;

import com.sun.net.httpserver.HttpServer;
import com.utn.vinoteca.features.geocoding.config.GeocodingProperties;
import com.utn.vinoteca.features.geocoding.provider.AutocompleteQuery;
import com.utn.vinoteca.features.geocoding.provider.GeocodedPlace;
import com.utn.vinoteca.features.geocoding.provider.GeocodingUnavailableException;
import com.utn.vinoteca.features.geocoding.provider.GeocodingUnavailableException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** El cliente de Geoapify contra un servidor FALSO en esta maquina: nunca se llama al proveedor real. */
@ExtendWith(OutputCaptureExtension.class)
class GeoapifyGeocodingProviderTest {

    private static final String KEY = "clave-secreta-de-prueba";
    private static final String ADDRESS = "Calle Privada 1234";

    private HttpServer server;
    private final AtomicReference<String> requested = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String body = "{\"results\":[]}";
    private volatile long delayMillis;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requested.set(exchange.getRequestURI().getRawPath() + "?" + exchange.getRequestURI().getRawQuery());
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            byte[] response = body.getBytes(StandardCharsets.UTF_8);
            if (status == 302) {
                exchange.getResponseHeaders().add("Location", "http://127.0.0.1:1/otro");
            }
            exchange.sendResponseHeaders(status, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private GeoapifyGeocodingProvider provider(String key, String baseUrl) {
        return new GeoapifyGeocodingProvider(new GeocodingProperties(key, baseUrl, Duration.ofSeconds(1),
                Duration.ofMillis(500), null, null, null, null, null, null, null, null));
    }

    private GeoapifyGeocodingProvider provider() {
        return provider(KEY, "http://127.0.0.1:" + server.getAddress().getPort());
    }

    private void assertFails(Reason reason, Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(GeocodingUnavailableException.class, ex -> {
            assertThat(ex.getReason()).isEqualTo(reason);
            // Sin causa: las excepciones de red incluyen la URL con la clave y la busqueda.
            assertThat(ex.getCause()).isNull();
            assertThat(ex.getMessage()).doesNotContain(KEY, ADDRESS);
        });
    }

    @Test
    void searchSendsKeyTextBiasAndFormat_encoded() {
        provider().search("Av. Colón & {x} #5", 3);

        String url = URLDecoder.decode(requested.get(), StandardCharsets.UTF_8);
        assertThat(url).startsWith("/v1/geocode/search?")
                .contains("text=Av. Colón & {x} #5", "limit=3", "format=json", "lang=es", "apiKey=" + KEY,
                        "bias=proximity:-57.5575,-38.0023|countrycode:ar");
        assertThat(requested.get()).doesNotContain(" ", "#", "{");
    }

    private String requestedFor(AutocompleteQuery query) {
        provider().autocomplete(query);
        return URLDecoder.decode(requested.get(), StandardCharsets.UTF_8);
    }

    @Test
    void autocompleteIsLimitedToACircleOrToArgentina() {
        assertThat(requestedFor(new AutocompleteQuery("Col", null, -38.0023, -57.5575, 25_000, 10)))
                .startsWith("/v1/geocode/autocomplete?")
                .contains("text=Col", "limit=10", "format=json", "lang=es", "apiKey=" + KEY,
                        "filter=circle:-57.5575,-38.0023,25000", "bias=proximity:-57.5575,-38.0023")
                .doesNotContain("type=");
        assertThat(requestedFor(new AutocompleteQuery("Balcarce", "city", -38.0023, -57.5575, 0, 1)))
                .contains("filter=countrycode:ar", "bias=proximity:", "type=city");
        assertThat(requestedFor(new AutocompleteQuery("Col", null, null, null, 0, 10)))
                .contains("filter=countrycode:ar").doesNotContain("bias=");
        assertThat(requestedFor(new AutocompleteQuery("Güemes", "street", -38.0023, -57.5575, 25_000, 10)))
                .startsWith("/v1/geocode/search?")
                .contains("type=street", "filter=circle:-57.5575,-38.0023,25000");
        assertThat(new AutocompleteQuery(ADDRESS, null, null, null, 0, 1).toString()).doesNotContain(ADDRESS);
    }

    @Test
    void aSlowAutocompleteTimesOut_withoutLoggingTheText(CapturedOutput output) {
        delayMillis = 2_000;

        assertFails(Reason.TIMEOUT, () -> provider().autocomplete(new AutocompleteQuery(ADDRESS, null, null, null, 0, 5)));

        assertThat(output.getAll()).doesNotContain(KEY, ADDRESS, "apiKey");
    }

    @Test
    void theDefaultReadTimeoutIsTenSeconds() {
        assertThat(new GeocodingProperties(KEY, null, null, null, null, null, null, null, null, null, null, null)
                .readTimeout()).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void resultsAreNormalized_andUnusableOnesSkipped() {
        body = """
                {"results":[
                  {"formatted":"Avenida Colón 1000, Mar del Plata","street":"Avenida Colón","housenumber":"1000",
                   "city":"Mar del Plata","state":"Buenos Aires","postcode":"B7600","country_code":"ar",
                   "lat":-38.0110447881,"lon":-57.535133311,"result_type":"building","otro":{"x":1}},
                  {"formatted":"sin punto"},
                  {"lat":123,"lon":0},
                  {"lat":-38,"lon":-57,"country_code":"zzz","state":"%s"}
                ],"query":{}}""".formatted("p".repeat(150));

        List<GeocodedPlace> places = provider().search(ADDRESS, 5);

        assertThat(places).hasSize(2);
        GeocodedPlace first = places.get(0);
        assertThat(first.street()).isEqualTo("Avenida Colón");
        assertThat(first.streetNumber()).isEqualTo("1000");
        assertThat(first.province()).isEqualTo("Buenos Aires");
        assertThat(first.zipCode()).isEqualTo("B7600");
        assertThat(first.countryCode()).isEqualTo("AR");
        assertThat(first.latitude()).isEqualTo(new BigDecimal("-38.011045"));
        assertThat(first.precision()).isEqualTo("building");
        assertThat(places.get(1).countryCode()).isNull();
        assertThat(places.get(1).street()).isNull();
        assertThat(places.get(1).province()).hasSize(100);
        assertThat(first.toString()).doesNotContain("Colón");
    }

    @Test
    void reverseSendsTheCoordinates_andAnEmptyAnswerIsNotAnError() {
        assertThat(provider().reverse(new BigDecimal("-38.005500"), new BigDecimal("-57.542600"))).isEmpty();
        assertThat(requested.get()).startsWith("/v1/geocode/reverse?lat=-38.005500&lon=-57.542600&limit=1");
    }

    @Test
    void providerErrorsAreClassified_andNothingPrivateIsLogged(CapturedOutput output) {
        int[] codes = {401, 403, 429, 500, 302};
        Reason[] reasons = {Reason.REJECTED_KEY, Reason.REJECTED_KEY, Reason.QUOTA_EXCEEDED, Reason.BAD_RESPONSE,
                Reason.BAD_RESPONSE};
        body = "{\"message\":\"Invalid apiKey " + KEY + "\"}";

        for (int i = 0; i < codes.length; i++) {
            status = codes[i];
            assertFails(reasons[i], () -> provider().search(ADDRESS, 5));
        }

        assertThat(output.getAll()).contains("motivo=REJECTED_KEY")
                .doesNotContain(KEY, ADDRESS, "apiKey", "Calle+Privada", "Calle%20Privada", "127.0.0.1:");
    }

    @Test
    void unexpectedBodiesAreRejected() {
        for (String unexpected : new String[]{"", "<html>", "{}", "{\"results\":{}}", "[1,2]", "{\"results\":[],",
                "x".repeat(1024 * 1024 + 10)}) {
            body = unexpected;
            assertFails(Reason.BAD_RESPONSE, () -> provider().search(ADDRESS, 5));
        }
    }

    @Test
    void aSlowProviderTimesOut(CapturedOutput output) {
        delayMillis = 2_000;

        assertFails(Reason.TIMEOUT, () -> provider().reverse(new BigDecimal("-38.1"), new BigDecimal("-57.1")));

        assertThat(output.getAll()).doesNotContain(KEY, "-38.1", "apiKey");
    }

    @Test
    void anUnreachableProviderIsAConnectionError(CapturedOutput output) {
        GeoapifyGeocodingProvider unreachable = provider(KEY, "http://127.0.0.1:1");

        assertFails(Reason.CONNECTION, () -> unreachable.search(ADDRESS, 5));

        assertThat(output.getAll()).doesNotContain(KEY, ADDRESS, "apiKey");
    }

    @Test
    void withoutApiKeyNothingIsSent() {
        GeoapifyGeocodingProvider unconfigured = provider("  ", "http://127.0.0.1:" + server.getAddress().getPort());

        assertFails(Reason.NOT_CONFIGURED, () -> unconfigured.search(ADDRESS, 5));

        assertThat(requested.get()).isNull();
        assertThat(new GeocodingProperties(KEY, null, null, null, null, null, null, null, null, null, null, null)
                .toString()).doesNotContain(KEY).contains("***");
    }
}
