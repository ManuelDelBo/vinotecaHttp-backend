package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.features.payment.mercadopago.MercadoPagoWebhookService.Reply;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.DelegatingServletInputStream;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** El cuerpo no se toca sin firma valida y nunca se carga completo si supera el tope. */
class MercadoPagoWebhookControllerTest {

    private static final int MAX = MercadoPagoWebhookService.MAX_BODY_BYTES;

    private final MercadoPagoWebhookService service = mock(MercadoPagoWebhookService.class);
    private final MercadoPagoWebhookController controller = new MercadoPagoWebhookController(service);
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    @Test
    void withoutAValidSignature_theBodyIsNeverRead() throws Exception {
        when(service.authenticate(any(), any(), any())).thenReturn(Reply.UNAUTHORIZED);

        assertThat(controller.receive(null, "r", "ORD1", "order", request).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        verify(request, never()).getInputStream();
        verify(service, never()).handle(any(), any(), any(), any());
    }

    @Test
    void aDeclaredLengthOverTheLimit_isRefusedWithoutReadingAnything() throws Exception {
        when(service.authenticate(any(), any(), any())).thenReturn(null);
        when(request.getContentLengthLong()).thenReturn((long) MAX + 1);

        assertThat(controller.receive("s", "r", "ORD1", "order", request).getStatusCode())
                .isEqualTo(HttpStatus.CONTENT_TOO_LARGE);

        verify(request, never()).getInputStream();
        verify(service, never()).handle(any(), any(), any(), any());
    }

    @Test
    void anUndeclaredLength_stopsReadingJustPastTheLimit() throws Exception {
        when(service.authenticate(any(), any(), any())).thenReturn(null);
        when(request.getContentLengthLong()).thenReturn(-1L);
        AtomicLong served = new AtomicLong();
        InputStream endless = new InputStream() {
            @Override
            public int read() {
                served.incrementAndGet();
                return 'a';
            }

            @Override
            public int read(byte[] b, int off, int len) {
                served.addAndGet(len);
                java.util.Arrays.fill(b, off, off + len, (byte) 'a');
                return len;
            }
        };
        when(request.getInputStream()).thenReturn(new DelegatingServletInputStream(endless));

        assertThat(controller.receive("s", "r", "ORD1", "order", request).getStatusCode())
                .isEqualTo(HttpStatus.CONTENT_TOO_LARGE);

        assertThat(served.get()).isLessThanOrEqualTo(MAX + 1L);
        verify(service, never()).handle(any(), any(), any(), any());
    }

    @Test
    void aBodyWithinTheLimit_goesToTheService() throws Exception {
        when(service.authenticate(any(), any(), any())).thenReturn(null);
        when(request.getContentLengthLong()).thenReturn(2L);
        when(request.getInputStream()).thenReturn(new DelegatingServletInputStream(
                new java.io.ByteArrayInputStream("{}".getBytes())));
        when(service.handle(any(), any(), any(), any())).thenReturn(Reply.OK);

        assertThat(controller.receive("s", "r", "ORD1", "order", request).getStatusCode()).isEqualTo(HttpStatus.OK);

        verify(service).handle("r", "ORD1", "order", "{}".getBytes());
    }
}
