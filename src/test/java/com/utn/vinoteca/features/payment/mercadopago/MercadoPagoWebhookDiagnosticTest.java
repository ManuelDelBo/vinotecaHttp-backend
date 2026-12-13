package com.utn.vinoteca.features.payment.mercadopago;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoWebhookService.Reply;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Formatos de firma admitidos: el recibido siempre; en Sandbox ademas data.id en minusculas. */
class MercadoPagoWebhookDiagnosticTest {

    private static final String ID = "ORDTST01ABCDEF1234567890";
    private static final String LOWER_ID = ID.toLowerCase(Locale.ROOT);
    private static final String REQUEST = "pedido-de-prueba-1";
    private static final String TEST_SECRET = "secreto-de-prueba";
    private static final String PRODUCTION_SECRET = "secreto-productivo";

    private static final String REJECTED = "Webhook de Mercado Pago rechazado: MISMATCH";
    private static final String ACCEPTED = "Webhook de Mercado Pago autenticado: formato de data.id=";

    private final MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
    private final MercadoPagoWebhookEventRepository events = mock(MercadoPagoWebhookEventRepository.class);
    private final Logger logger = (Logger) LoggerFactory.getLogger(MercadoPagoWebhookService.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void captureLog() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void releaseLog() {
        logger.detachAppender(appender);
    }

    private MercadoPagoWebhookService service(String mode) {
        return new MercadoPagoWebhookService(MercadoPagoTestProperties.of(mode, MercadoPagoTestProperties.test(),
                MercadoPagoTestProperties.production()), processor, events);
    }

    private static String signature(String secret, String signedId) {
        String ts = String.valueOf(Instant.now().getEpochSecond());
        return "ts=" + ts + ",v1=" + MercadoPagoSignature.sign(secret, signedId, REQUEST, ts);
    }

    /** El estado que devuelve el endpoint real. */
    private int httpStatus(String mode, String signature) {
        return new MercadoPagoWebhookController(service(mode))
                .receive(signature, REQUEST, ID, "order", new MockHttpServletRequest())
                .getStatusCode().value();
    }

    private List<String> logged() {
        return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void theIdAsReceived_isAccepted_andReportsTheFormat() {
        assertThat(service("test").authenticate(signature(TEST_SECRET, ID), REQUEST, ID)).isNull();

        assertThat(logged()).containsExactly(ACCEPTED + "ORIGINAL");
    }

    @Test
    void theLowercaseFormatOfRealNotifications_isAcceptedInSandbox() {
        assertThat(service("test").authenticate(signature(TEST_SECRET, LOWER_ID), REQUEST, ID)).isNull();

        assertThat(logged()).containsExactly(ACCEPTED + "MINUSCULAS");
    }

    @Test
    void anotherSecretOrAnotherId_isRejectedInBothFormats() {
        assertThat(httpStatus("test", signature("otro-secreto", ID))).isEqualTo(401);
        assertThat(httpStatus("test", signature("otro-secreto", LOWER_ID))).isEqualTo(401);
        assertThat(httpStatus("test", signature(TEST_SECRET, LOWER_ID + "x"))).isEqualTo(401);

        assertThat(logged()).containsExactly(REJECTED, REJECTED, REJECTED);
        verifyNoInteractions(processor, events);
    }

    @Test
    void theLowercaseFormat_keepsTheTimeTolerance() {
        String ts = String.valueOf(Instant.now().minusSeconds(3600).getEpochSecond());
        String old = "ts=" + ts + ",v1=" + MercadoPagoSignature.sign(TEST_SECRET, LOWER_ID, REQUEST, ts);

        assertThat(httpStatus("test", old)).isEqualTo(401);
        assertThat(logged()).containsExactly("Webhook de Mercado Pago rechazado: TIMESTAMP_OUT_OF_TOLERANCE");
        verifyNoInteractions(processor, events);
    }

    @Test
    void invalidSignatures_areRejected() {
        MercadoPagoWebhookService service = service("test");

        assertThat(service.authenticate("ts=1,v1=" + "0".repeat(64), REQUEST, ID)).isEqualTo(Reply.UNAUTHORIZED);
        assertThat(service.authenticate("basura", REQUEST, ID)).isEqualTo(Reply.UNAUTHORIZED);

        assertThat(logged()).containsExactly(REJECTED, "Webhook de Mercado Pago rechazado: MALFORMED");
        verifyNoInteractions(processor, events);
    }

    @Test
    void missingData_isRejected_withoutAnyDiagnostic() {
        MercadoPagoWebhookService service = service("test");
        String signature = signature(TEST_SECRET, LOWER_ID);

        assertThat(service.authenticate(null, REQUEST, ID)).isEqualTo(Reply.UNAUTHORIZED);
        assertThat(service.authenticate(signature, null, ID)).isEqualTo(Reply.UNAUTHORIZED);
        assertThat(service.authenticate(signature, REQUEST, null)).isEqualTo(Reply.UNAUTHORIZED);

        assertThat(logged()).containsExactly(
                "Webhook de Mercado Pago rechazado: MISSING_SIGNATURE",
                "Webhook de Mercado Pago rechazado: MISSING_REQUEST_ID",
                "Webhook de Mercado Pago rechazado: MISSING_DATA_ID");
        verifyNoInteractions(processor, events);
    }

    @Test
    void production_onlyAcceptsTheIdAsReceived() {
        int status = httpStatus("production", signature(PRODUCTION_SECRET, LOWER_ID));
        assertThat(service("production").authenticate(signature(PRODUCTION_SECRET, ID), REQUEST, ID)).isNull();

        assertThat(status).isEqualTo(401);
        assertThat(logged()).containsExactly(REJECTED);
        verifyNoInteractions(processor, events);
    }

    @Test
    void theLogNeverCarriesTheIdTheSignatureOrTheSecret() {
        String signature = signature(TEST_SECRET, LOWER_ID);

        service("test").authenticate(signature, REQUEST, ID);

        assertThat(logged()).singleElement().asString().doesNotContainIgnoringCase(ID)
                .doesNotContain(TEST_SECRET, REQUEST, signature.substring(signature.indexOf("v1=") + 3), "request-id:");
    }
}
