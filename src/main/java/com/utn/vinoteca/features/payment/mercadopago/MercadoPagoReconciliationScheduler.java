package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.config.AppTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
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

    /** Fallos de comunicacion seguidos con los que se da a Mercado Pago por caido hasta la proxima vuelta. */
    static final int MAX_UNANSWERED = 3;

    /** Hasta cuando se sigue consultando sola una order sin estado final. Despues queda para verificar a mano. */
    static final Duration GIVE_UP_AFTER = Duration.ofDays(60);

    private final MercadoPagoProperties properties;
    private final MercadoPagoOrderRepository checkouts;
    private final MercadoPagoOrderProcessor processor;

    @Scheduled(fixedDelayString = "${app.mercadopago.reconciliation.interval-ms:300000}",
            initialDelayString = "${app.mercadopago.reconciliation.initial-delay-ms:120000}")
    public void reconcile() {
        run();
    }

    /**
     * Devuelve cuantas orders se revisaron. El fallo de una no frena a las demas: se anota, pasa al final de la cola y se
     * reintenta mas adelante. Solo se corta la vuelta si Mercado Pago no responde varias veces seguidas.
     */
    public int run() {
        if (properties.queryProblem() != null) {
            return 0;
        }
        LocalDateTime now = AppTime.now();
        List<MercadoPagoOrderEntity> due = checkouts.findDue(now.minusMinutes(15), now.minusHours(1),
                now.minusHours(6), now.minusDays(1), now.minusDays(7), now.minusDays(29), now.minus(GIVE_UP_AFTER),
                PageRequest.of(0, BATCH));
        int checked = 0;
        int unanswered = 0;
        for (MercadoPagoOrderEntity order : due) {
            String mpOrderId = order.getMpOrderId();
            try {
                processor.process(mpOrderId);
                checked++;
                unanswered = 0;
            } catch (MercadoPagoUnavailableException e) {
                if (e.getReason() == MercadoPagoUnavailableException.Reason.NOT_AVAILABLE) {
                    log.warn("Conciliacion con Mercado Pago suspendida: la integracion no esta disponible");
                    break;
                }
                log.warn("Conciliacion: no se pudo consultar la order {} ({})", mpOrderId, e.getReason());
                failed(mpOrderId);
                unanswered = e.getReason() == MercadoPagoUnavailableException.Reason.COMMUNICATION ? unanswered + 1 : 0;
                if (unanswered >= MAX_UNANSWERED) {
                    log.warn("Conciliacion interrumpida: Mercado Pago no respondio {} veces seguidas", unanswered);
                    break;
                }
            } catch (RuntimeException e) {
                StackTraceElement[] trace = e.getStackTrace();
                log.error("Conciliacion: error al procesar la order {}: {} en {}", mpOrderId,
                        e.getClass().getSimpleName(), trace.length == 0 ? "?" : trace[0]);
                failed(mpOrderId);
            }
        }
        checkouts.findGivenUp(now.minus(GIVE_UP_AFTER), PageRequest.of(0, BATCH)).forEach(order -> {
            try {
                processor.reportGivenUp(order.getMpOrderId());
            } catch (RuntimeException e) {
                log.error("Conciliacion: no se pudo avisar por la order {}: {}", order.getMpOrderId(),
                        e.getClass().getSimpleName());
            }
        });
        return checked;
    }

    /** Si ni siquiera se puede anotar el fallo, se sigue con las demas. */
    private void failed(String mpOrderId) {
        try {
            processor.verificationFailed(mpOrderId);
        } catch (RuntimeException e) {
            log.error("Conciliacion: no se pudo anotar el fallo de la order {}: {}", mpOrderId,
                    e.getClass().getSimpleName());
        }
    }
}
