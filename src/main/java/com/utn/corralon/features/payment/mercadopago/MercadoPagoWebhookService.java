package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.payment.mercadopago.MercadoPagoSignature.Outcome;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * Recibe los avisos de Mercado Pago. El aviso solo sirve de senal: se valida su firma, se anota para auditoria y se
 * consulta la order a Mercado Pago; nada se aprueba por lo que diga el aviso.
 */
@Slf4j
@Service
public class MercadoPagoWebhookService {

    /** Diferencia maxima entre el {@code ts} firmado y la hora actual (segun el ejemplo del SDK oficial). */
    static final Duration TOLERANCE = Duration.ofMinutes(5);

    static final int MAX_BODY_BYTES = 64 * 1024;

    public enum Reply { OK, UNAUTHORIZED, NOT_FOUND, UNAVAILABLE, TOO_LARGE }

    private final MercadoPagoProperties properties;
    private final MercadoPagoOrderProcessor processor;
    private final MercadoPagoWebhookEventRepository events;
    private final JsonMapper json = JsonMapper.builder().build();

    public MercadoPagoWebhookService(MercadoPagoProperties properties, MercadoPagoOrderProcessor processor,
                                     MercadoPagoWebhookEventRepository events) {
        this.properties = properties;
        this.processor = processor;
        this.events = events;
    }

    /**
     * Primer paso, SIN tocar el cuerpo: comprueba la configuracion y la firma, que solo depende de cabeceras y de la URL
     * (el manifiesto usa {@code data.id}, {@code x-request-id} y {@code ts}). Devuelve null si se puede seguir y leer el
     * cuerpo; si no, la respuesta que corresponde. Los parametros llegan tal cual los envio Mercado Pago: sin recortar ni
     * cambiar mayusculas.
     */
    public Reply authenticate(String xSignature, String xRequestId, String dataId) {
        if (!properties.enabled()) {
            return Reply.NOT_FOUND;
        }
        String problem = properties.webhookProblem();
        if (problem != null) {
            log.warn("Webhook de Mercado Pago sin configuracion completa: revisar {}", problem);
            return Reply.UNAVAILABLE;
        }

        Outcome outcome = verify(xSignature, xRequestId, dataId);
        String format = "ORIGINAL";
        // Sandbox: los avisos reales de Orders firman con el data.id en minusculas (comprobado el 2026-12-10); el
        // simulador del panel lo usa tal cual. Misma clave y misma tolerancia. Produccion sigue sin admitirlo.
        if (outcome == Outcome.MISMATCH && properties.isTestMode()
                && !dataId.toLowerCase(Locale.ROOT).equals(dataId)) {
            outcome = verify(xSignature, xRequestId, dataId.toLowerCase(Locale.ROOT));
            format = "MINUSCULAS";
        }
        if (outcome != Outcome.VALID) {
            // Sin datos del pedido, sin la firma ni el cuerpo; y sin guardar nada: cualquiera puede mandar basura.
            log.warn("Webhook de Mercado Pago rechazado: {}", outcome);
            return Reply.UNAUTHORIZED;
        }
        if (properties.isTestMode()) {
            log.info("Webhook de Mercado Pago autenticado: formato de data.id={}", format);
        }
        return null;
    }

    private Outcome verify(String xSignature, String xRequestId, String dataId) {
        return MercadoPagoSignature.verify(xSignature, xRequestId, dataId, properties.active().webhookSecret(),
                TOLERANCE, Instant.now());
    }

    /** Camino completo (firma, tamano y procesamiento) para un cuerpo ya leido. */
    public Reply receive(String xSignature, String xRequestId, String dataId, String queryType, byte[] body) {
        Reply rejected = authenticate(xSignature, xRequestId, dataId);
        return rejected != null ? rejected : handle(xRequestId, dataId, queryType, body);
    }

    /**
     * Segundo paso: solo para avisos ya autenticados con {@link #authenticate}. Nada se procesa sin pasar por ahi.
     *
     * @param body null si no hubo cuerpo
     */
    public Reply handle(String xRequestId, String dataId, String queryType, byte[] body) {
        if (body != null && body.length > MAX_BODY_BYTES) {
            return Reply.TOO_LARGE;
        }

        String topic = queryType;
        String action = null;
        String bodyDataId = null;
        if (body != null && body.length > 0) {
            try {
                JsonNode root = json.readTree(body);
                action = text(root, "action");
                bodyDataId = text(root.path("data"), "id");
                if (topic == null) {
                    topic = text(root, "type");
                }
            } catch (RuntimeException e) {
                log.warn("Cuerpo ilegible en un webhook firmado de Mercado Pago");
            }
        }

        MercadoPagoWebhookEventEntity event = events.save(MercadoPagoWebhookEventEntity.builder()
                .requestId(cut(xRequestId, 100))
                .dataId(cut(dataId, 64))
                .topic(cut(topic == null ? "unknown" : topic, 40))
                .action(cut(action, 60))
                .signatureValid(true)
                .receivedAt(AppTime.now())
                .build());

        String result;
        Reply reply = Reply.OK;
        if (!"order".equals(topic)) {
            result = "IGNORED_TOPIC";
        } else if (bodyDataId != null && !bodyDataId.equals(dataId)) {
            // Lo firmado es el data.id de la URL: si el cuerpo dice otra cosa, no se confia en ninguno de los dos.
            result = "IGNORED_MISMATCH";
        } else if (!MercadoPagoOrderProcessor.isValidId(dataId)) {
            result = "IGNORED_ID";
        } else {
            try {
                result = processor.process(dataId).name();
            } catch (MercadoPagoUnavailableException e) {
                if (e.getReason() == MercadoPagoUnavailableException.Reason.NOT_FOUND) {
                    // Por ejemplo, un aviso de prueba del panel con un identificador inventado.
                    result = "NOT_FOUND";
                } else {
                    // Mercado Pago vuelve a enviarlo, y la conciliacion tambien lo revisa.
                    result = "RETRY_" + e.getReason().name();
                    reply = Reply.UNAVAILABLE;
                }
            } catch (RuntimeException e) {
                log.error("Error procesando un aviso de Mercado Pago: {}", e.getClass().getSimpleName());
                result = "ERROR";
                reply = Reply.UNAVAILABLE;
            }
        }

        event.setResult(cut(result, 32));
        event.setProcessedAt(AppTime.now());
        events.save(event);
        return reply;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? null : value.asString("");
    }

    private static String cut(String value, int max) {
        return value == null ? null : value.length() <= max ? value : value.substring(0, max);
    }
}
