package com.utn.vinoteca.features.order.scheduler;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.order.service.IOrderLifecycleService;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "app.orders.expiration",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class OrderExpirationScheduler {

    private final OrderRepository orderRepository;
    private final IOrderLifecycleService orderLifecycleService;
    private final MercadoPagoAttemptResolver mercadoPagoAttempts;

    @Scheduled(
            fixedDelayString = "${app.orders.expiration.interval-ms:60000}",
            initialDelayString = "${app.orders.expiration.initial-delay-ms:60000}"
    )
    public void expirePendingOrders() {

        LocalDateTime referenceTime = AppTime.now();
        List<UUID> expiredOrderIds = orderRepository
                .findExpiredOrderExternalIds(OrderStatus.PENDING_PAYMENT, referenceTime);

        if (expiredOrderIds.isEmpty()) {
            return;
        }

        log.info("Found {} expired order(s) to cancel", expiredOrderIds.size());

        for (UUID orderId : expiredOrderIds) {
            try {
                // Con un pago de Mercado Pago cobrado, en proceso o sin confirmar, el pedido y su stock se conservan.
                if (!mercadoPagoAttempts.mayCancel(orderId)) {
                    mercadoPagoAttempts.reportRetained(orderId);
                    continue;
                }
                // Cada llamada abre su propia transaccion. Un fallo aislado
                // no impide procesar los demas pedidos vencidos.
                boolean cancelled = orderLifecycleService.expireIfDue(orderId, referenceTime);
                if (cancelled) {
                    log.info("Order {} expired and was cancelled", orderId);
                }
            } catch (Exception ex) {
                log.error("Failed to expire order {}", orderId, ex);
            }
        }
    }
}
