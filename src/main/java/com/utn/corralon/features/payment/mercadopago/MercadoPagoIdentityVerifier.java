package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Antes de usar el token, comprueba que sea de la cuenta configurada para el entorno activo. En Sandbox ademas tiene
 * que ser una cuenta de prueba, para que un token real puesto por error no pueda cobrar. Si no se puede comprobar, la
 * integracion no se usa. Nunca registra el token ni la respuesta (trae datos personales).
 */
@Slf4j
@Component
public class MercadoPagoIdentityVerifier {

    /** Tras un rechazo no se vuelve a preguntar enseguida. */
    static final Duration RETRY_AFTER = Duration.ofMinutes(1);

    private static final int MAX_RESPONSE_BYTES = 256 * 1024;

    private record Reply(int status, byte[] body) {
    }

    private final MercadoPagoProperties properties;
    private final RestClient client;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();

    private volatile boolean verified;
    private volatile Instant rejectedAt;

    @Autowired
    public MercadoPagoIdentityVerifier(MercadoPagoProperties properties) {
        this(properties, Clock.systemUTC());
    }

    MercadoPagoIdentityVerifier(MercadoPagoProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;

        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    /** @throws MercadoPagoUnavailableException si la cuenta no es la esperada o no se pudo comprobar */
    public void requireVerified() {
        if (verified) {
            return;
        }
        synchronized (this) {
            if (verified) {
                return;
            }
            if (rejectedAt != null && clock.instant().isBefore(rejectedAt.plus(RETRY_AFTER))) {
                throw new MercadoPagoUnavailableException(Reason.NOT_AVAILABLE);
            }
            String problem = check();
            if (problem != null) {
                rejectedAt = clock.instant();
                log.warn("No se pudo confirmar la cuenta de Mercado Pago del modo {}: {}. La integracion no se usa",
                        properties.mode(), problem);
                throw new MercadoPagoUnavailableException(Reason.NOT_AVAILABLE);
            }
            verified = true;
        }
    }

    /** Que no coincide, sin valores; null si esta todo. */
    private String check() {
        MercadoPagoProperties.Credentials credentials = properties.active();
        try {
            Reply reply = client.get().uri(properties.identityUrl())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + credentials.accessToken())
                    .exchange((sent, response) -> new Reply(response.getStatusCode().value(),
                            response.getBody().readNBytes(MAX_RESPONSE_BYTES)));
            if (reply.status() != 200) {
                return "respuesta HTTP " + reply.status();
            }
            JsonNode root = json.readTree(reply.body());
            if (!credentials.collectorId().equals(root.path("id").asString(""))) {
                return "la cuenta no es la configurada";
            }
            if (!credentials.siteId().equals(root.path("site_id").asString(""))) {
                return "el pais de la cuenta no es el configurado";
            }
            return properties.isTestMode() && !isTestAccount(root) ? "no es una cuenta de prueba" : null;
        } catch (RuntimeException e) {
            return "no se pudo consultar (" + e.getClass().getSimpleName() + ")";
        }
    }

    private static boolean isTestAccount(JsonNode root) {
        boolean tagged = false;
        for (JsonNode tag : root.path("tags")) {
            tagged |= "test_user".equals(tag.asString(""));
        }
        JsonNode flag = root.path("test_data").path("test_user");
        return tagged && flag.isBoolean() && flag.asBoolean();
    }
}
