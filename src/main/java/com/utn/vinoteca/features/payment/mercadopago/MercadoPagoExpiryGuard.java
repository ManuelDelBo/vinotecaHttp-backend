package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.config.AppTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

/**
 * Decide si un pedido vencido puede cancelarse sin riesgo cuando tiene orders de Mercado Pago. Se cancela solo cuando
 * hay certeza de que no existe un pago aprobado ni en curso. Con un pago en proceso, con un estado que no se reconoce o
 * si no se pudo consultar, el pedido y su stock se conservan y se vuelve a intentar.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MercadoPagoExpiryGuard {

    /** Estados finales sin cobro: no hace falta volver a preguntar. */
    private static final Set<String> FINAL_WITHOUT_PAYMENT = Set.of("failed", "canceled", "refunded");

    /** Mientras algo esta en curso no se pregunta mas seguido que esto. */
    static final Duration RECHECK = Duration.ofMinutes(5);

    private final MercadoPagoOrderRepository checkouts;
    private final MercadoPagoOrderProcessor processor;

    /** Se llama fuera de toda transaccion: consulta (y puede cancelar) en Mercado Pago. */
    public boolean mayCancel(UUID orderId) {
        for (MercadoPagoOrderEntity known : checkouts.findKnownByOrder(orderId)) {
            if (known.getMpStatus() != null && FINAL_WITHOUT_PAYMENT.contains(known.getMpStatus())) {
                continue;
            }
            if (("processing".equals(known.getMpStatus()) || "action_required".equals(known.getMpStatus()))
                    && known.getUpdatedAt().isAfter(AppTime.now().minus(RECHECK))) {
                return false;
            }
            try {
                // Con el pedido vencido, process() ya cancela en Mercado Pago la order que siga abierta.
                MercadoPagoVerdict verdict = processor.process(known.getMpOrderId());
                if (verdict != MercadoPagoVerdict.CLOSED && verdict != MercadoPagoVerdict.PAID_NOT_APPLIED) {
                    log.info("El pedido {} vencio pero su pago en Mercado Pago no esta cerrado ({}): no se cancela",
                            orderId, verdict);
                    return false;
                }
            } catch (MercadoPagoUnavailableException e) {
                log.warn("No se pudo confirmar el estado en Mercado Pago del pedido {} ({}): no se cancela",
                        orderId, e.getReason());
                return false;
            }
        }
        return true;
    }

    /**
     * Solo lectura, sin llamadas externas: el pago esta en curso segun lo ultimo guardado. La cancelacion manual del
     * pedido se frena para no dejar sin pedido un cobro en proceso.
     */
    public boolean paymentInFlight(UUID orderId) {
        return checkouts.findKnownByOrder(orderId).stream().anyMatch(known ->
                "processing".equals(known.getMpStatus())
                        || ("action_required".equals(known.getMpStatus())
                        && !"waiting_payment".equals(known.getMpStatusDetail())));
    }
}
