package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoSignature.Outcome;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La firma se calcula aca con el procedimiento del validador oficial del SDK de Mercado Pago, sin usar el codigo que se
 * prueba: manifiesto {@code id:<data.id>;request-id:<x-request-id>;ts:<ts>;} con HMAC-SHA256 en hexadecimal.
 */
class MercadoPagoSignatureTest {

    private static final String SECRET = "secreto-ficticio-de-prueba";
    private static final String ID = "ORD01ABCDEF1234567890";
    private static final String REQUEST = "5a7e3c1e-0000-4000-8000-123456789abc";
    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final Duration TOLERANCE = Duration.ofMinutes(5);

    private static String hmac(String secret, String manifest) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String header(String ts, String id, String request) {
        return "ts=" + ts + ",v1=" + hmac(SECRET, "id:" + id + ";request-id:" + request + ";ts:" + ts + ";");
    }

    private static String ts(Instant at) {
        return String.valueOf(at.getEpochSecond());
    }

    private static Outcome verify(String signature, String request, String id, String secret) {
        return MercadoPagoSignature.verify(signature, request, id, secret, TOLERANCE, NOW);
    }

    @Test
    void aValidSignature_isAccepted() {
        assertThat(verify(header(ts(NOW), ID, REQUEST), REQUEST, ID, SECRET)).isEqualTo(Outcome.VALID);
    }

    @Test
    void theSignatureTheServiceItselfProduces_isAccepted() {
        String ts = ts(NOW);
        String header = "ts=" + ts + ",v1=" + MercadoPagoSignature.sign(SECRET, ID, REQUEST, ts);
        assertThat(verify(header, REQUEST, ID, SECRET)).isEqualTo(Outcome.VALID);
    }

    @Test
    void headerKeysAreCaseInsensitive_andSpacesAroundPartsAreTolerated_likeTheSdk() {
        String ts = ts(NOW);
        String hash = hmac(SECRET, "id:" + ID + ";request-id:" + REQUEST + ";ts:" + ts + ";");
        assertThat(verify("TS=" + ts + " , V1=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.VALID);
        assertThat(verify("extra=1,ts=" + ts + ",v1=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.VALID);
    }

    @Test
    void millisecondTimestamps_areAccepted_andOldOnesStillRejected() {
        String millis = String.valueOf(NOW.toEpochMilli());
        assertThat(verify(header(millis, ID, REQUEST), REQUEST, ID, SECRET)).isEqualTo(Outcome.VALID);

        String oldMillis = String.valueOf(NOW.minusSeconds(3600).toEpochMilli());
        assertThat(verify(header(oldMillis, ID, REQUEST), REQUEST, ID, SECRET))
                .isEqualTo(Outcome.TIMESTAMP_OUT_OF_TOLERANCE);
    }

    @Test
    void tamperedValues_areRejected() {
        String header = header(ts(NOW), ID, REQUEST);

        assertThat(verify(header, REQUEST, "ORD01ABCDEF1234567891", SECRET)).isEqualTo(Outcome.MISMATCH);
        assertThat(verify(header, "otro-request-id", ID, SECRET)).isEqualTo(Outcome.MISMATCH);
        assertThat(verify(header, REQUEST, ID, "otro-secreto")).isEqualTo(Outcome.MISMATCH);

        String flipped = header.substring(0, header.length() - 1) + (header.endsWith("0") ? "1" : "0");
        assertThat(verify(flipped, REQUEST, ID, SECRET)).isEqualTo(Outcome.MISMATCH);

        String ts = ts(NOW);
        String hash = hmac(SECRET, "id:" + ID + ";request-id:" + REQUEST + ";ts:" + ts + ";");
        assertThat(verify("ts=" + (Long.parseLong(ts) + 1) + ",v1=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.MISMATCH);
        assertThat(verify("ts=" + ts + ",v1=" + hash.toUpperCase(), REQUEST, ID, SECRET)).isEqualTo(Outcome.MISMATCH);
        assertThat(verify("ts=" + ts + ",v1=" + hash.substring(1), REQUEST, ID, SECRET)).isEqualTo(Outcome.MISMATCH);
    }

    @Test
    void valuesAreNotNormalized() {
        // El id se firma tal cual llego: ni en minusculas ni recortado.
        String upper = "ORD01ABCDEF1234567890";
        String header = header(ts(NOW), upper, REQUEST);

        assertThat(verify(header, REQUEST, upper.toLowerCase(), SECRET)).isEqualTo(Outcome.MISMATCH);
        assertThat(verify(header, REQUEST, " " + upper, SECRET)).isEqualTo(Outcome.MISMATCH);
        assertThat(verify(header, REQUEST + " ", upper, SECRET)).isEqualTo(Outcome.MISMATCH);
    }

    @Test
    void expiredOrFutureTimestamps_areRejected_onlyAfterTheHashMatches() {
        assertThat(verify(header(ts(NOW.minusSeconds(301)), ID, REQUEST), REQUEST, ID, SECRET))
                .isEqualTo(Outcome.TIMESTAMP_OUT_OF_TOLERANCE);
        assertThat(verify(header(ts(NOW.plusSeconds(301)), ID, REQUEST), REQUEST, ID, SECRET))
                .isEqualTo(Outcome.TIMESTAMP_OUT_OF_TOLERANCE);
        assertThat(verify(header(ts(NOW.minusSeconds(299)), ID, REQUEST), REQUEST, ID, SECRET)).isEqualTo(Outcome.VALID);

        // Una firma vieja y ademas falsa se informa como falsa: el vencimiento no adelanta nada.
        assertThat(verify("ts=" + ts(NOW.minusSeconds(3600)) + ",v1=" + "0".repeat(64), REQUEST, ID, SECRET))
                .isEqualTo(Outcome.MISMATCH);
    }

    @Test
    void withoutASecret_nothingIsAccepted_evenAnEmptyKeySignature() {
        String forgedWithEmptyKey = "ts=" + ts(NOW) + ",v1="
                + hmac("x", "id:" + ID + ";request-id:" + REQUEST + ";ts:" + ts(NOW) + ";");

        assertThat(verify(header(ts(NOW), ID, REQUEST), REQUEST, ID, null)).isEqualTo(Outcome.NO_SECRET);
        assertThat(verify(header(ts(NOW), ID, REQUEST), REQUEST, ID, "")).isEqualTo(Outcome.NO_SECRET);
        assertThat(verify(forgedWithEmptyKey, REQUEST, ID, "   ")).isEqualTo(Outcome.NO_SECRET);
    }

    @Test
    void missingParameters_areRejected() {
        String header = header(ts(NOW), ID, REQUEST);

        assertThat(verify(null, REQUEST, ID, SECRET)).isEqualTo(Outcome.MISSING_SIGNATURE);
        assertThat(verify("  ", REQUEST, ID, SECRET)).isEqualTo(Outcome.MISSING_SIGNATURE);
        assertThat(verify(header, null, ID, SECRET)).isEqualTo(Outcome.MISSING_REQUEST_ID);
        assertThat(verify(header, "", ID, SECRET)).isEqualTo(Outcome.MISSING_REQUEST_ID);
        assertThat(verify(header, REQUEST, null, SECRET)).isEqualTo(Outcome.MISSING_DATA_ID);
        assertThat(verify(header, REQUEST, " ", SECRET)).isEqualTo(Outcome.MISSING_DATA_ID);
    }

    @Test
    void anIdRequestIdOrTimestampLeftOutOfTheManifest_doesNotValidate() {
        // El SDK omitiria el id del manifiesto si faltara: aca tambien hay que firmarlo, o se rechaza.
        String ts = ts(NOW);
        String withoutId = "ts=" + ts + ",v1=" + hmac(SECRET, "request-id:" + REQUEST + ";ts:" + ts + ";");

        assertThat(verify(withoutId, REQUEST, null, SECRET)).isEqualTo(Outcome.MISSING_DATA_ID);
        assertThat(verify(withoutId, REQUEST, ID, SECRET)).isEqualTo(Outcome.MISMATCH);
    }

    @Test
    void malformedHeaders_areRejected() {
        String hash = hmac(SECRET, "id:" + ID + ";request-id:" + REQUEST + ";ts:" + ts(NOW) + ";");

        assertThat(verify("basura", REQUEST, ID, SECRET)).isEqualTo(Outcome.MALFORMED);
        assertThat(verify("ts=,v1=", REQUEST, ID, SECRET)).isEqualTo(Outcome.MALFORMED);
        assertThat(verify("v1=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.MISSING_TIMESTAMP);
        assertThat(verify("ts=" + ts(NOW), REQUEST, ID, SECRET)).isEqualTo(Outcome.MISSING_HASH);
        assertThat(verify("ts=" + ts(NOW) + ",v2=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.MISSING_HASH);
        assertThat(verify("ts=abc,v1=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.MALFORMED);
        assertThat(verify("ts=-5,v1=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.MALFORMED);
        assertThat(verify("ts=" + "9".repeat(40) + ",v1=" + hash, REQUEST, ID, SECRET)).isEqualTo(Outcome.MALFORMED);
    }
}
