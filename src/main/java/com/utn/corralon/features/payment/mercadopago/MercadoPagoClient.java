package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Llamadas a Orders API de Mercado Pago. Nunca se registran el token, el cuerpo enviado ni la respuesta: solo el codigo HTTP
 * y el tipo de falla.
 */
@Slf4j
@Component
public class MercadoPagoClient {

    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;

    public record CreatedOrder(String id, String checkoutUrl, String status) {
    }

    private record Reply(int status, byte[] body) {
    }

    private final MercadoPagoProperties properties;
    private final RestClient client;
    private final JsonMapper json = JsonMapper.builder().build();

    public MercadoPagoClient(MercadoPagoProperties properties) {
        this.properties = properties;

        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                // Sin redirecciones: el token no se reenvia a otro servidor.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());

        this.client = RestClient.builder().requestFactory(factory).baseUrl(properties.baseUrl()).build();
    }

    public CreatedOrder createOrder(MercadoPagoOrderRequest request) {
        if (properties.problem() != null) {
            throw new MercadoPagoUnavailableException(Reason.NOT_AVAILABLE);
        }

        Reply reply;
        try {
            reply = client.post().uri("/v1/orders")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.accessTokenTest())
                    .header("X-Idempotency-Key", request.idempotencyKey().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.writeValueAsBytes(body(request)))
                    .exchange((sent, response) -> new Reply(response.getStatusCode().value(),
                            response.getBody().readNBytes(MAX_RESPONSE_BYTES)));
        } catch (RuntimeException e) {
            log.warn("Mercado Pago no respondio al crear la order: {}", e.getClass().getSimpleName());
            throw new MercadoPagoUnavailableException(Reason.COMMUNICATION);
        }

        if (reply.status() != 200 && reply.status() != 201) {
            log.warn("Mercado Pago no creo la order: HTTP {}", reply.status());
            // Bloqueada, con limite de pedidos o con error propio: no se sabe si llego a crearse.
            boolean unknown = reply.status() == 423 || reply.status() == 429 || reply.status() >= 500;
            throw new MercadoPagoUnavailableException(unknown ? Reason.COMMUNICATION : Reason.REJECTED);
        }
        return parse(reply.body(), request);
    }

    private Map<String, Object> body(MercadoPagoOrderRequest request) {
        // Mapas ordenados: al repetir una clave de idempotencia el contenido tiene que ser el mismo.
        List<Map<String, Object>> items = request.items().stream()
                .map(item -> ordered("external_code", item.code(), "title", item.title(), "quantity", 1,
                        "unit_price", money(item.amount())))
                .toList();
        String back = properties.returnUrl();

        return ordered(
                "type", "online",
                "processing_mode", "manual",
                // Sin modo binario ("automatic"): se admiten pagos pendientes y en proceso.
                "capture_mode", "automatic_async",
                "external_reference", request.externalReference(),
                "total_amount", money(request.total()),
                "expiration_time", request.expirationTime(),
                "items", items,
                "config", ordered(
                        "online", ordered("success_url", back, "failure_url", back, "pending_url", back,
                                "auto_return", "approved"),
                        // Sin efectivo ni cajeros automaticos.
                        "payment_method", ordered("not_allowed_types", List.of("ticket", "atm"))));
    }

    private static Map<String, Object> ordered(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    /** La order devuelta tiene que ser la pedida y de la cuenta de prueba configurada. */
    private CreatedOrder parse(byte[] body, MercadoPagoOrderRequest request) {
        try {
            JsonNode root = json.readTree(body);
            String id = root.path("id").asString("");
            String url = root.path("checkout_url").asString("");
            String status = root.path("status").asString("");

            if (!id.isBlank() && id.length() <= 64 && url.length() <= 500 && isMercadoPago(url)
                    && "created".equals(status)
                    && properties.collectorId().equals(root.path("user_id").asString(""))
                    && request.externalReference().equals(root.path("external_reference").asString(""))
                    && request.total().compareTo(new BigDecimal(root.path("total_amount").asString("-1"))) == 0
                    && "ARS".equals(root.path("currency").asString("ARS"))) {
                return new CreatedOrder(id, url, status);
            }
        } catch (RuntimeException e) {
            log.warn("Respuesta ilegible de Mercado Pago: {}", e.getClass().getSimpleName());
        }
        log.warn("Mercado Pago devolvio una order incompleta, distinta o de otra cuenta");
        throw new MercadoPagoUnavailableException(Reason.BAD_RESPONSE);
    }

    private static boolean isMercadoPago(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost() == null ? "" : uri.getHost();
            return "https".equals(uri.getScheme())
                    && (host.endsWith(".mercadopago.com") || host.endsWith(".mercadopago.com.ar"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
