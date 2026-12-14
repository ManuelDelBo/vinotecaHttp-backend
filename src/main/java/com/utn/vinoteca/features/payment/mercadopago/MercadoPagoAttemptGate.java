package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BusinessRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Regla unica contra los pagos dobles: mientras un intento de Mercado Pago no este cerrado sin cobro, el pedido no
 * cambia de medio, no genera otra order y no se cancela ni vence.
 * <p>
 * Solo lee la base y se llama CON EL PEDIDO BLOQUEADO, justo antes de modificarlo. Lo que sabe de cada intento es lo
 * ultimo que confirmo Mercado Pago: quien necesita ponerlo al dia usa antes {@link MercadoPagoAttemptResolver}, fuera de
 * toda transaccion. Sin una confirmacion, el intento cuenta como pendiente.
 */
@Component
@RequiredArgsConstructor
public class MercadoPagoAttemptGate {

    /** Estados que Mercado Pago informa para una order terminada sin cobro (o con el dinero ya devuelto). */
    private static final Set<String> CLOSED_WITHOUT_CHARGE = Set.of("failed", "canceled", "expired", "refunded");

    /** Estados en los que hay dinero del cliente cobrado o en disputa. */
    private static final Set<String> CHARGED = Set.of("processed", "charged_back");

    /** Estados de una order abierta: se puede volver a mandar al cliente a ese mismo enlace. */
    private static final Set<String> OPEN = Set.of("created", "action_required");

    static final String PREPARING = "Estamos preparando tu pago. Probá de nuevo en unos segundos.";
    static final String PAID = "Mercado Pago registra un cobro para este pedido. No pagues de nuevo: "
            + "si el pedido no figura como pagado, comunicate con la vinoteca.";
    static final String PENDING = "El pago de este pedido está pendiente de verificación en Mercado Pago. "
            + "No pagues de nuevo: probá otra vez en unos minutos.";

    private final MercadoPagoOrderRepository checkouts;
    private final MercadoPagoTransactionRepository transactions;

    /** @throws BusinessRuleException si algun intento del pedido no esta resuelto */
    public void requireResolved(UUID orderId) {
        requireResolved(orderId, checkout -> false);
    }

    /**
     * @param reusable order abierta que se va a volver a entregar al cliente en lugar de crear otra
     * @throws BusinessRuleException si algun otro intento del pedido no esta resuelto
     */
    public void requireResolved(UUID orderId, Predicate<MercadoPagoOrderEntity> reusable) {
        blocker(orderId, reusable).ifPresent(message -> {
            throw new BusinessRuleException(message);
        });
    }

    /** Para lo que invita a pagar o da por pagado por otra via: basta con que no haya un cobro de Mercado Pago. */
    public void requireNoCharge(UUID orderId) {
        List<MercadoPagoOrderEntity> attempts = checkouts.findByOrder(orderId);
        if (attempts.isEmpty()) {
            return;
        }
        boolean charged = transactions.findByPayment_IdOrderById(attempts.get(0).getPayment().getId()).stream()
                .anyMatch(transaction -> "processed".equals(transaction.getStatus()));
        if (charged) {
            throw new BusinessRuleException(PAID);
        }
    }

    public boolean isResolved(UUID orderId) {
        return blocker(orderId, checkout -> false).isEmpty();
    }

    private Optional<String> blocker(UUID orderId, Predicate<MercadoPagoOrderEntity> reusable) {
        List<MercadoPagoOrderEntity> attempts = checkouts.findByOrder(orderId);
        if (attempts.isEmpty()) {
            return Optional.empty();
        }
        Set<Long> withCharge = transactions.findByPayment_IdOrderById(attempts.get(0).getPayment().getId()).stream()
                .filter(transaction -> "processed".equals(transaction.getStatus()))
                .map(transaction -> transaction.getOrder().getId())
                .collect(Collectors.toSet());
        LocalDateTime abandoned = AppTime.now().minus(MercadoPagoCheckoutService.ABANDONED_AFTER);

        for (MercadoPagoOrderEntity attempt : attempts) {
            String status = attempt.getMpStatus();
            if (attempt.getMpOrderId() == null) {
                // Sin identificador el enlace nunca llego al cliente: no pudo pagar. Salvo que se este creando ahora.
                if (attempt.getStatus() == MercadoPagoOrderStatus.CREATING && attempt.getUpdatedAt().isAfter(abandoned)) {
                    return Optional.of(PREPARING);
                }
                continue;
            }
            if ("refunded".equals(status)) {
                continue;
            }
            if (withCharge.contains(attempt.getId()) || (status != null && CHARGED.contains(status))) {
                return Optional.of(PAID);
            }
            if (status != null && CLOSED_WITHOUT_CHARGE.contains(status)) {
                continue;
            }
            // Sin estado todavia: recien creada y nunca consultada. Tambien se puede volver a entregar su enlace.
            boolean open = status == null || OPEN.contains(status);
            if (!open || !reusable.test(attempt)) {
                return Optional.of(PENDING);
            }
        }
        return Optional.empty();
    }
}
