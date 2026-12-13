package com.utn.vinoteca.features.payment.mercadopago;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

/**
 * Valida la firma {@code x-signature} de los avisos de Mercado Pago. Sigue el validador oficial del SDK de Node
 * (mercadopago/sdk-nodejs, src/utils/webhook/index.ts):
 * <ul>
 *   <li>cabecera {@code ts=<numero>,v1=<hex>}: se corta por coma y por el primer {@code =}; la clave se compara sin
 *       distinguir mayusculas; las claves desconocidas se ignoran;</li>
 *   <li>manifiesto {@code id:<data.id>;request-id:<x-request-id>;ts:<ts>;}</li>
 *   <li>HMAC-SHA256 con el secreto de la aplicacion, en hexadecimal, comparado en tiempo constante;</li>
 *   <li>la tolerancia del {@code ts} se controla despues de comprobar el hash.</li>
 * </ul>
 * Diferencias a proposito, mas estrictas que el SDK: {@code data.id} y {@code x-request-id} son obligatorios (el SDK
 * los omite del manifiesto si faltan); y no se normaliza nada: el {@code data.id} y el {@code x-request-id} se usan
 * exactamente como llegaron (sin minusculas, sin recortar). Un valor vacio o solo espacios cuenta como faltante.
 * <p>
 * Pendiente de confirmar en Sandbox: que Orders API firme con este mismo manifiesto, si el {@code ts} viene en segundos
 * (como supone el SDK) o en milisegundos (como el ejemplo de la documentacion de Orders: aqui se admiten ambos segun
 * la cantidad de digitos) y si los reintentos conservan el {@code ts} original.
 */
public final class MercadoPagoSignature {

    public enum Outcome {
        VALID,
        NO_SECRET,
        MISSING_SIGNATURE,
        MISSING_REQUEST_ID,
        MISSING_DATA_ID,
        MALFORMED,
        MISSING_TIMESTAMP,
        MISSING_HASH,
        MISMATCH,
        TIMESTAMP_OUT_OF_TOLERANCE
    }

    private static final List<String> SUPPORTED_VERSIONS = List.of("v1");

    private MercadoPagoSignature() {
    }

    public static Outcome verify(String xSignature, String xRequestId, String dataId, String secret,
                                 Duration tolerance, Instant now) {
        if (secret == null || secret.isBlank()) {
            return Outcome.NO_SECRET;
        }
        if (isBlank(xSignature)) {
            return Outcome.MISSING_SIGNATURE;
        }
        if (isBlank(xRequestId)) {
            return Outcome.MISSING_REQUEST_ID;
        }
        if (isBlank(dataId)) {
            return Outcome.MISSING_DATA_ID;
        }

        String ts = null;
        java.util.Map<String, String> hashes = new java.util.HashMap<>();
        for (String part : xSignature.split(",")) {
            int eq = part.indexOf('=');
            if (eq == -1) {
                continue;
            }
            String key = part.substring(0, eq).trim().toLowerCase(java.util.Locale.ROOT);
            String value = part.substring(eq + 1).trim();
            if (key.isEmpty() || value.isEmpty()) {
                continue;
            }
            if (key.equals("ts")) {
                ts = value;
            } else if (key.matches("v\\d+")) {
                hashes.put(key, value);
            }
        }

        if (ts == null && hashes.isEmpty()) {
            return Outcome.MALFORMED;
        }
        if (ts == null) {
            return Outcome.MISSING_TIMESTAMP;
        }
        if (!ts.matches("\\d{1,16}")) {
            return Outcome.MALFORMED;
        }

        String received = null;
        for (String version : SUPPORTED_VERSIONS) {
            if (hashes.containsKey(version)) {
                received = hashes.get(version);
                break;
            }
        }
        if (received == null) {
            return Outcome.MISSING_HASH;
        }

        String manifest = "id:" + dataId + ";request-id:" + xRequestId + ";ts:" + ts + ";";
        String computed = hmacSha256Hex(secret, manifest);
        if (!MessageDigest.isEqual(computed.getBytes(StandardCharsets.UTF_8), received.getBytes(StandardCharsets.UTF_8))) {
            return Outcome.MISMATCH;
        }

        if (tolerance != null) {
            long value = Long.parseLong(ts);
            // Trece digitos o mas: milisegundos. Menos: segundos.
            Instant sent = ts.length() >= 13 ? Instant.ofEpochMilli(value) : Instant.ofEpochSecond(value);
            if (Duration.between(sent, now).abs().compareTo(tolerance) > 0) {
                return Outcome.TIMESTAMP_OUT_OF_TOLERANCE;
            }
        }
        return Outcome.VALID;
    }

    /** Solo para las pruebas: genera la firma que Mercado Pago enviaria. */
    static String sign(String secret, String dataId, String requestId, String ts) {
        return hmacSha256Hex(secret, "id:" + dataId + ";request-id:" + requestId + ";ts:" + ts + ";");
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String hmacSha256Hex(String secret, String manifest) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 no disponible", e);
        }
    }
}
