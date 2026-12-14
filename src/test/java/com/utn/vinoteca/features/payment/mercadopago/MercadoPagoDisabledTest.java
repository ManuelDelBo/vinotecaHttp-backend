package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class MercadoPagoDisabledTest {

    private static MercadoPagoProperties properties(boolean enabled, String mode, String token, String url) {
        var credentials = new MercadoPagoProperties.Credentials(token, "secreto-ficticio", "123456", "", url, "MLA",
                java.util.List.of("www.mercadopago.com.ar"));
        return new MercadoPagoProperties(enabled, mode, credentials, null, null, null, null, null);
    }

    @Test
    void anythingMissing_leavesItUnavailable_withoutTouchingTheDatabase() {
        String url = "https://example.test/mp";
        assertThat(properties(true, "test", "token-ficticio", url).problem()).isNull();
        assertThat(new MercadoPagoProperties(false, null, null, null, null, null, null, null).problem())
                .isEqualTo("MERCADOPAGO_ENABLED");
        assertThat(properties(true, "prod", "token-ficticio", url).problem()).isEqualTo("MERCADOPAGO_MODE");
        assertThat(properties(true, "test", " ", url).problem()).isEqualTo("MERCADOPAGO_ACCESS_TOKEN_TEST");
        assertThat(properties(true, "test", "token-ficticio", "http://localhost:8081").problem())
                .isEqualTo("MERCADOPAGO_RETURN_URL_TEST");

        for (MercadoPagoProperties incomplete : new MercadoPagoProperties[]{
                properties(false, "test", "token-ficticio", url), properties(true, "test", "", url)}) {
            OrderRepository orders = mock(OrderRepository.class);
            PaymentRepository payments = mock(PaymentRepository.class);
            MercadoPagoClient client = mock(MercadoPagoClient.class);
            MercadoPagoCheckoutService service = new MercadoPagoCheckoutService(incomplete, client,
                    mock(MercadoPagoOrderRepository.class), orders, payments, mock(PlatformTransactionManager.class),
                    mock(jakarta.persistence.EntityManager.class), mock(MercadoPagoAttemptResolver.class),
                    mock(MercadoPagoAttemptGate.class));

            assertThatThrownBy(() -> service.checkout(UUID.randomUUID(), "alguien@test.com"))
                    .isInstanceOf(MercadoPagoUnavailableException.class);
            verifyNoInteractions(orders, payments, client);
        }
    }

    @Test
    void theOrderAlwaysExpiresBeforeThePurchase_inWholeMinutes() {
        java.time.LocalDateTime now = java.time.LocalDateTime.of(2026, 1, 1, 10, 0, 30);

        assertThat(MercadoPagoCheckoutService.validity(now, now.plusMinutes(60)).toString()).isEqualTo("PT58M");
        assertThat(MercadoPagoCheckoutService.validity(now, now.plusHours(24).minusSeconds(1)).toString())
                .isEqualTo("PT23H57M");
        assertThat(MercadoPagoCheckoutService.validity(now, now.plusMinutes(4)))
                .isLessThan(MercadoPagoCheckoutService.MIN_VALIDITY);
    }

    @Test
    void secretsNeverAppearInTheTextOfTheProperties() {
        assertThat(properties(true, "test", "token-ficticio", "https://example.test").toString())
                .doesNotContain("token-ficticio", "secreto-ficticio");
    }
}
