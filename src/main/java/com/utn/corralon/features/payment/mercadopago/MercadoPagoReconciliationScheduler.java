package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.config.AppTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Conciliacion: vuelve a consultar a Mercado Pago las orders que todavia pueden cambiar, para recuperar avisos perdidos,
 * detectar pagos en proceso y alertar a las 48 horas. Solo actua con la integracion configurada.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.mercadopago.reconciliation", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class MercadoPagoReconciliationScheduler {

    static final int BATCH = 50;

    private final MercadoPagoProperties properties;
    private final MercadoPagoOrderRepository checkouts;
    private final MercadoPagoOrderProcessor processor;

    @Scheduled(fixedDelayString = "${app.mercadopago.reconciliation.interval-ms:300000}",
            initialDelayString = "${app.mercadopago.reconciliation.initial-delay-ms:120000}")
    public void reconcile() {
        run();
    }

    /** Devuelve cuantas orders se revisaron. */
    public int run() {
        if (properties.queryProblem() != null) {
            return 0;
        }
        LocalDateTime now = AppTime.now();
        List<MercadoPagoOrderEntity> open = checkouts.findOpen(now.minusDays(29), now.minusDays(7), PageRequest.of(0, BATCH));
        int checked = 0;
        for (MercadoPagoOrderEntity order : open) {
            try {
                processor.process(order.getMpOrderId());
                checked++;
            } catch (MercadoPagoUnavailableException e) {
                // Se reintenta en la proxima vuelta; si Mercado Pago no responde no tiene sentido seguir.
                log.warn("Conciliacion con Mercado Pago interrumpida: {}", e.getReason());
                if (e.getReason() != MercadoPagoUnavailableException.Reason.NOT_FOUND) {
                    break;
                }
            } catch (RuntimeException e) {
                log.error("Conciliacion: no se pudo revisar una order: {}", e.getClass().getSimpleName());
            }
        }
        return checked;
    }
}
