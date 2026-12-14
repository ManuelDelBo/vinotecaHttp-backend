package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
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
import java.time.Instant;
import java.util.UUID;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Llamadas a Orders API de Mercado Pago. Nunca se registran el token, el cuerpo enviado ni la respuesta: solo el codigo HTTP,
 * el tipo de falla y, si la creacion es rechazada, los codigos filtrados por {@link MercadoPagoErrorDetails}.
 */
@Slf4j
@Component
public class MercadoPagoClient {

    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;

    public record CreatedOrder(String id, String checkoutUrl, String status) {
    }

    private record Reply(int status, byte[] body, String requestId) {
        Reply(int status, byte[] body) {
            this(status, body, null);
        }
    }

    public record RemotePayment(String id, String status, String statusDetail, BigDecimal amount,
                                BigDecimal paidAmount) {
    }

    /** Reembolso o contracargo informado por la order. */
    public record RemoteAdjustment(String id, String paymentId, BigDecimal amount, String status) {
    }

    /** Lo que Mercado Pago informa de una order: es la unica fuente para decidir sobre un pago. */
    public record RemoteOrder(String id, String status, String statusDetail, String externalReference,
                              BigDecimal totalAmount, BigDecimal totalPaidAmount, String currency, String userId,
                              Instant lastUpdated, List<RemotePayment> payments, List<RemoteAdjustment> refunds,
                              List<RemoteAdjustment> chargebacks, String applicationId) {
    }

    public enum CancelResult { CANCELED, NOT_CANCELABLE }

    private final MercadoPagoProperties properties;
    private final RestClient client;
    private final JsonMapper json = JsonMapper.builder().build();

    private final MercadoPagoIdentityVerifier identity;

    public MercadoPagoClient(MercadoPagoProperties properties, MercadoPagoIdentityVerifier identity) {
        this.properties = properties;
        this.identity = identity;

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
        identity.requireVerified();

        Reply reply;
        try {
            reply = client.post().uri("/v1/orders")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.active().accessToken())
                    .header("X-Idempotency-Key", request.idempotencyKey().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.writeValueAsBytes(body(request)))
                    .exchange((sent, response) -> new Reply(response.getStatusCode().value(),
                            response.getBody().readNBytes(MAX_RESPONSE_BYTES),
                            response.getHeaders().getFirst("x-request-id")));
        } catch (RuntimeException e) {
            log.warn("Mercado Pago no respondio al crear la order: {}", e.getClass().getSimpleName());
            throw new MercadoPagoUnavailableException(Reason.COMMUNICATION);
        }

        if (reply.status() != 200 && reply.status() != 201) {
            log.warn("Mercado Pago no creo la order: HTTP {} {}", reply.status(),
                    MercadoPagoErrorDetails.describe(reply.body(), reply.requestId()));
            // Bloqueada, con limite de pedidos o con error propio: no se sabe si llego a crearse.
            boolean unknown = reply.status() == 423 || reply.status() == 429 || reply.status() >= 500;
            throw new MercadoPagoUnavailableException(unknown ? Reason.COMMUNICATION : Reason.REJECTED);
        }
        return parse(reply.body(), request);
    }

    /** Consulta una order. {@code orderId} ya tiene que estar validado (solo letras, numeros, guion y guion bajo). */
    public RemoteOrder getOrder(String orderId) {
        requireAvailable();
        Reply reply;
        try {
            reply = client.get().uri("/v1/orders/{id}", orderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.active().accessToken())
                    .exchange((sent, response) -> new Reply(response.getStatusCode().value(),
                            response.getBody().readNBytes(MAX_RESPONSE_BYTES)));
        } catch (RuntimeException e) {
            log.warn("Mercado Pago no respondio a la consulta de la order: {}", e.getClass().getSimpleName());
            throw new MercadoPagoUnavailableException(Reason.COMMUNICATION);
        }

        if (reply.status() == 404) {
            throw new MercadoPagoUnavailableException(Reason.NOT_FOUND);
        }
        if (reply.status() != 200) {
            log.warn("Mercado Pago no devolvio la order: HTTP {}", reply.status());
            // 401/403 son de configuracion y 429/5xx del proveedor: en ningun caso se sabe el estado.
            throw new MercadoPagoUnavailableException(Reason.COMMUNICATION);
        }
        RemoteOrder order = parseOrder(reply.body());
        if (!orderId.equals(order.id())) {
            log.warn("Mercado Pago devolvio una order distinta de la consultada");
            throw new MercadoPagoUnavailableException(Reason.BAD_RESPONSE);
        }
        return order;
    }

    /** Cancela una order sin pago en curso. 409: ya no se puede (pago en proceso, aprobada o ya cancelada). */
    public CancelResult cancelOrder(String orderId, UUID idempotencyKey) {
        requireAvailable();
        Reply reply;
        try {
            reply = client.post().uri("/v1/orders/{id}/cancel", orderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.active().accessToken())
                    .header("X-Idempotency-Key", idempotencyKey.toString())
                    .exchange((sent, response) -> new Reply(response.getStatusCode().value(),
                            response.getBody().readNBytes(MAX_RESPONSE_BYTES)));
        } catch (RuntimeException e) {
            log.warn("Mercado Pago no respondio a la cancelacion de la order: {}", e.getClass().getSimpleName());
            throw new MercadoPagoUnavailableException(Reason.COMMUNICATION);
        }

        if (reply.status() == 200) {
            return CancelResult.CANCELED;
        }
        if (reply.status() == 409) {
            return CancelResult.NOT_CANCELABLE;
        }
        log.warn("Mercado Pago no cancelo la order: HTTP {}", reply.status());
        throw new MercadoPagoUnavailableException(reply.status() == 404 ? Reason.NOT_FOUND : Reason.COMMUNICATION);
    }

    private void requireAvailable() {
        if (properties.queryProblem() != null) {
            throw new MercadoPagoUnavailableException(Reason.NOT_AVAILABLE);
        }
        identity.requireVerified();
    }

    private RemoteOrder parseOrder(byte[] body) {
        try {
            JsonNode root = json.readTree(body);
            String id = text(root, "id");
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("sin id");
            }
            JsonNode transactions = root.path("transactions");

            List<RemotePayment> payments = new ArrayList<>();
            for (JsonNode node : transactions.path("payments")) {
                payments.add(new RemotePayment(text(node, "id"), text(node, "status"), text(node, "status_detail"),
                        decimal(node, "amount"), decimal(node, "paid_amount")));
            }
            List<RemoteAdjustment> refunds = new ArrayList<>();
            for (JsonNode node : transactions.path("refunds")) {
                refunds.add(new RemoteAdjustment(text(node, "id"), text(node, "transaction_id"),
                        decimal(node, "amount"), text(node, "status")));
            }
            List<RemoteAdjustment> chargebacks = new ArrayList<>();
            for (JsonNode node : transactions.path("chargebacks")) {
                chargebacks.add(new RemoteAdjustment(text(node, "id"), text(node, "transaction_id"), null,
                        text(node, "status")));
            }

            String updated = text(root, "last_updated_date");
            return new RemoteOrder(id, text(root, "status"), text(root, "status_detail"),
                    text(root, "external_reference"), decimal(root, "total_amount"), decimal(root, "total_paid_amount"),
                    text(root, "currency"), text(root, "user_id"),
                    updated == null ? null : Instant.parse(updated), payments, refunds, chargebacks,
                    text(root.path("integration_data"), "application_id"));
        } catch (RuntimeException e) {
            log.warn("Respuesta ilegible de Mercado Pago al consultar la order: {}", e.getClass().getSimpleName());
            throw new MercadoPagoUnavailableException(Reason.BAD_RESPONSE);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asString("");
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        String value = text(node, field);
        return value == null || value.isBlank() ? null : new BigDecimal(value);
    }

    private Map<String, Object> body(MercadoPagoOrderRequest request) {
        // Mapas ordenados: al repetir una clave de idempotencia el contenido tiene que ser el mismo.
        List<Map<String, Object>> items = request.items().stream()
                .map(item -> ordered("external_code", item.code(), "title", item.title(), "quantity", 1,
                        "unit_price", money(item.amount())))
                .toList();
        String back = properties.active().returnUrl();

        Map<String, Object> body = ordered(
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

        // Solo Sandbox, y solo si se configuro: en produccion no se envia ningun dato del cliente.
        String payer = properties.active().payerEmail();
        if (properties.isTestMode() && !payer.isEmpty()) {
            body.put("payer", ordered("email", payer));
        }
        return body;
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

    /** La order devuelta tiene que ser la pedida y de la cuenta configurada para el entorno activo. */
    private CreatedOrder parse(byte[] body, MercadoPagoOrderRequest request) {
        try {
            JsonNode root = json.readTree(body);
            String id = root.path("id").asString("");
            String url = root.path("checkout_url").asString("");
            String status = root.path("status").asString("");

            if (MercadoPagoOrderProcessor.isValidId(id) && url.length() <= 500 && isCheckoutUrl(url)
                    && "created".equals(status)
                    && properties.active().collectorId().equals(root.path("user_id").asString(""))
                    && sameApplication(text(root.path("integration_data"), "application_id"))
                    && request.externalReference().equals(root.path("external_reference").asString(""))
                    && request.total().compareTo(new BigDecimal(root.path("total_amount").asString("-1"))) == 0
                    && "ARS".equals(root.path("currency").asString(""))) {
                return new CreatedOrder(id, url, status);
            }
        } catch (RuntimeException e) {
            log.warn("Respuesta ilegible de Mercado Pago: {}", e.getClass().getSimpleName());
        }
        log.warn("Mercado Pago devolvio una order incompleta, distinta o de otra cuenta");
        throw new MercadoPagoUnavailableException(Reason.BAD_RESPONSE);
    }

    /** Se compara solo cuando hay un valor configurado y la respuesta lo informa. */
    private boolean sameApplication(String applicationId) {
        String expected = properties.active().applicationId();
        return expected.isEmpty() || applicationId == null || expected.equals(applicationId);
    }

    /** https, un dominio exacto de los configurados para el entorno, sin usuario ni puerto. */
    private boolean isCheckoutUrl(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equals(uri.getScheme()) && uri.getUserInfo() == null && uri.getPort() == -1
                    && uri.getHost() != null
                    && properties.active().checkoutHosts().contains(uri.getHost().toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
