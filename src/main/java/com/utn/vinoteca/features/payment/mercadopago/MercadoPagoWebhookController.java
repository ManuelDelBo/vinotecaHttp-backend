package com.utn.vinoteca.features.payment.mercadopago;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Endpoint publico (sin sesion) que llama Mercado Pago. Su unica proteccion es la firma: sin firma valida responde 401
 * y no hace nada. Nunca devuelve datos.
 *
 * <p>La firma solo depende de cabeceras y de la URL, asi que se comprueba ANTES de leer el cuerpo. Despues, el cuerpo se
 * lee con tope: nunca se carga en memoria mas de {@link MercadoPagoWebhookService#MAX_BODY_BYTES} + 1 bytes.
 */
@Hidden
@RestController
@RequestMapping("/api/payments/mercadopago")
@RequiredArgsConstructor
public class MercadoPagoWebhookController {

    private final MercadoPagoWebhookService service;

    @PostMapping("/webhook")
    public ResponseEntity<Void> receive(
            @RequestHeader(value = "x-signature", required = false) String signature,
            @RequestHeader(value = "x-request-id", required = false) String requestId,
            @RequestParam(value = "data.id", required = false) String dataId,
            @RequestParam(value = "type", required = false) String type,
            HttpServletRequest request) {

        MercadoPagoWebhookService.Reply reply = service.authenticate(signature, requestId, dataId);
        if (reply == null) {
            byte[] body = readBounded(request);
            reply = body == null
                    ? MercadoPagoWebhookService.Reply.TOO_LARGE
                    : service.handle(requestId, dataId, type, body);
        }

        HttpStatus status = switch (reply) {
            case OK -> HttpStatus.OK;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case TOO_LARGE -> HttpStatus.CONTENT_TOO_LARGE;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(status).build();
    }

    /** El cuerpo, o null si supera el tope (declarado en Content-Length o, sin el, al leer el flujo). */
    private static byte[] readBounded(HttpServletRequest request) {
        int max = MercadoPagoWebhookService.MAX_BODY_BYTES;
        if (request.getContentLengthLong() > max) {
            return null;
        }
        try (InputStream in = request.getInputStream()) {
            byte[] body = in.readNBytes(max + 1);
            return body.length > max ? null : body;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
