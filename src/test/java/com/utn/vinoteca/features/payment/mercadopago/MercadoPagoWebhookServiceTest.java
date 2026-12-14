package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoWebhookService.Reply;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Lo que el webhook hace (y no hace) antes de consultar nada a Mercado Pago. */
class MercadoPagoWebhookServiceTest {

    private static MercadoPagoWebhookService service(boolean enabled, String secret, MercadoPagoOrderProcessor processor,
                                                     MercadoPagoWebhookEventRepository events) {
        return new MercadoPagoWebhookService(
                new MercadoPagoProperties(enabled, "test",
                        MercadoPagoTestProperties.credentials("token-ficticio", secret, "123456", ""), null,
                        null, null, null, null), processor, events);
    }

    @Test
    void whenDisabled_theEndpointDoesNotExist() {
        MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
        MercadoPagoWebhookEventRepository events = mock(MercadoPagoWebhookEventRepository.class);

        assertThat(service(false, "secreto", processor, events).receive("ts=1,v1=a", "r", "ORD1", "order", null))
                .isEqualTo(Reply.NOT_FOUND);

        verifyNoInteractions(processor, events);
    }

    @Test
    void withoutASecret_nothingIsProcessed() {
        MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
        MercadoPagoWebhookEventRepository events = mock(MercadoPagoWebhookEventRepository.class);

        assertThat(service(true, "  ", processor, events).receive("ts=1,v1=a", "r", "ORD1", "order", null))
                .isEqualTo(Reply.UNAVAILABLE);

        verifyNoInteractions(processor, events);
    }

    @Test
    void anUnsignedOrForgedNotice_isRejected_andNothingIsRecordedOrQueried() {
        MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
        MercadoPagoWebhookEventRepository events = mock(MercadoPagoWebhookEventRepository.class);
        MercadoPagoWebhookService service = service(true, "secreto", processor, events);

        assertThat(service.receive(null, "r", "ORD1", "order", "{}".getBytes())).isEqualTo(Reply.UNAUTHORIZED);
        assertThat(service.receive("ts=1,v1=" + "0".repeat(64), "r", "ORD1", "order", "{}".getBytes()))
                .isEqualTo(Reply.UNAUTHORIZED);
        assertThat(service.receive("ts=1,v1=a", null, "ORD1", "order", "{}".getBytes())).isEqualTo(Reply.UNAUTHORIZED);
        assertThat(service.receive("ts=1,v1=a", "r", null, "order", "{}".getBytes())).isEqualTo(Reply.UNAUTHORIZED);

        verifyNoInteractions(processor, events);
    }

    private static String signed(String secret, String id, String requestId) throws Exception {
        String ts = String.valueOf(Instant.now().getEpochSecond());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "ts=" + ts + ",v1=" + HexFormat.of().formatHex(mac.doFinal(
                ("id:" + id + ";request-id:" + requestId + ";ts:" + ts + ";").getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void anOversizedBody_withAValidSignature_isRefused_andNothingIsRecordedOrQueried() throws Exception {
        MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
        MercadoPagoWebhookEventRepository events = mock(MercadoPagoWebhookEventRepository.class);

        assertThat(service(true, "secreto", processor, events).receive(signed("secreto", "ORD1", "r"), "r", "ORD1",
                "order", new byte[MercadoPagoWebhookService.MAX_BODY_BYTES + 1])).isEqualTo(Reply.TOO_LARGE);

        verifyNoInteractions(processor, events);
    }

    @Test
    void anOversizedBody_withoutAValidSignature_isUnauthorized_notTooLarge() {
        MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
        MercadoPagoWebhookEventRepository events = mock(MercadoPagoWebhookEventRepository.class);

        assertThat(service(true, "secreto", processor, events).receive("ts=1,v1=a", "r", "ORD1", "order",
                new byte[MercadoPagoWebhookService.MAX_BODY_BYTES + 1])).isEqualTo(Reply.UNAUTHORIZED);

        verifyNoInteractions(processor, events);
    }

    @Test
    void authenticate_looksOnlyAtHeadersAndParameters() throws Exception {
        MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
        MercadoPagoWebhookEventRepository events = mock(MercadoPagoWebhookEventRepository.class);
        MercadoPagoWebhookService service = service(true, "secreto", processor, events);

        assertThat(service.authenticate(signed("secreto", "ORD1", "r"), "r", "ORD1")).isNull();
        assertThat(service.authenticate(null, "r", "ORD1")).isEqualTo(Reply.UNAUTHORIZED);
        assertThat(service.authenticate(signed("otro", "ORD1", "r"), "r", "ORD1")).isEqualTo(Reply.UNAUTHORIZED);

        verifyNoInteractions(processor, events);
    }

    @Test
    void theProcessorRejectsIdsThatCouldAlterTheRequestPath() {
        for (String bad : new String[]{null, "", "../x", "ORD1/cancel", "ORD 1", "ORD1?x=1", "a".repeat(65), "ORD\n1"}) {
            assertThat(MercadoPagoOrderProcessor.isValidId(bad)).as(String.valueOf(bad)).isFalse();
        }
        assertThat(MercadoPagoOrderProcessor.isValidId("ORD01ABC-xyz_9")).isTrue();
    }
}
