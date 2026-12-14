package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.repository.PaymentReviewRepository;
import com.utn.vinoteca.features.payment.service.IPaymentService;
import com.utn.vinoteca.features.stockMovement.service.IStockService;
import com.utn.vinoteca.features.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class MercadoPagoCaseServiceTest {

    private final MercadoPagoOrderProcessor processor = mock(MercadoPagoOrderProcessor.class);
    private final MercadoPagoCaseService service = new MercadoPagoCaseService(
            mock(MercadoPagoTransactionRepository.class), processor, mock(MercadoPagoAdjustmentRepository.class),
            mock(OrderRepository.class), mock(PaymentReviewRepository.class), mock(UserRepository.class),
            mock(IPaymentService.class), mock(IStockService.class), mock(MercadoPagoOrderRepository.class),
            mock(MercadoPagoAlerts.class), mock(com.utn.vinoteca.features.notifications.service.CustomerNotifier.class),
            mock(EntityManager.class),
            mock(PlatformTransactionManager.class));

    @Test
    void anUnknownCharge_isReportedInSpanish_withoutCallingMercadoPago() {
        assertThatThrownBy(() -> service.verify("PAY1"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("No encontramos el cobro: PAY1");
        assertThatThrownBy(() -> service.accept("PAY1", "admin@test.com"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("No encontramos el cobro: PAY1");
        verifyNoInteractions(processor);
    }
}
