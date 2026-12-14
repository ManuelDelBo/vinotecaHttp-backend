package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.exception.UnauthorizedException;
import java.time.LocalDateTime;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Pone al dia con Mercado Pago los intentos de un pedido ANTES de cambiar de medio, crear otra order, cancelarlo o
 * vencerlo: consulta cada uno, aplica lo que informa y cancela en Mercado Pago los que sigan abiertos sin ningun pago.
 * Si algo no se puede confirmar, no se cambia nada.
 * <p>
 * Siempre fuera de toda transaccion. No reemplaza a {@link MercadoPagoAttemptGate}: quien modifica el pedido vuelve a
 * comprobarlo con el pedido bloqueado, porque mientras tanto pudo aparecer otro intento.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.NOT_SUPPORTED)
public class MercadoPagoAttemptResolver {

    /** Estados finales sin cobro que ya confirmo Mercado Pago: no hace falta volver a preguntar. */
    private static final Set<String> FINAL_WITHOUT_PAYMENT = Set.of("failed", "canceled", "refunded");

    /** Mientras algo esta en curso, el vencimiento no pregunta mas seguido que esto. */
    static final Duration RECHECK = Duration.ofMinutes(5);

    /** Una actualizacion pedida desde la pantalla no consulta la misma order mas seguido que esto. */
    static final Duration MIN_BETWEEN_REFRESHES = Duration.ofSeconds(3);

    private static final String UNREACHABLE = "No pudimos verificar el estado del pago en Mercado Pago. "
            + "Tu pedido está protegido: no pagues de nuevo y probá en unos minutos.";

    private final MercadoPagoOrderRepository checkouts;
    private final MercadoPagoOrderProcessor processor;
    private final MercadoPagoAttemptGate gate;
    private final OrderRepository orders;
    private final EntityManager entityManager;
    private final MercadoPagoProperties properties;

    /** Antes de elegir transferencia. Si quien pide no puede hacerlo, no se consulta nada: lo rechaza el servicio. */
    public void beforeTransfer(UUID orderId, String username, boolean isAdmin) {
        try {
            if (mayAct(orderId, username, isAdmin) && !isExpired(orderId)) {
                resolve(orderId, checkout -> false);
            }
        } finally {
            forget();
        }
    }

    /** Antes de una cancelacion pedida por el cliente o por el personal. */
    public void beforeCancel(UUID orderId, String username, boolean isStaff) {
        try {
            if (mayAct(orderId, username, isStaff)) {
                resolve(orderId, checkout -> false);
            }
        } finally {
            forget();
        }
    }

    /** Antes de iniciar Checkout Pro. La order que cumpla {@code reusable} se conserva abierta. */
    void beforeCheckout(UUID orderId, String username, Predicate<MercadoPagoOrderEntity> reusable) {
        try {
            if (mayAct(orderId, username, false) && !isExpired(orderId)) {
                resolve(orderId, reusable);
            }
        } finally {
            forget();
        }
    }

    /**
     * El dueño esta esperando la confirmacion: se consulta lo que no esta cerrado, por el mismo camino que un aviso o la
     * conciliacion, para no depender de que el webhook haya llegado. Lo que se aplica sale solo de Mercado Pago.
     *
     * @return si Mercado Pago informa un pago en proceso
     */
    boolean refresh(UUID orderId, String username) {
        try {
            if (!mayAct(orderId, username, false)) {
                throw new UnauthorizedException("Solo podés ver tus propios pedidos.");
            }
            boolean paid = orders.findByExternalId(orderId)
                    .map(order -> order.getStatus() == OrderStatus.PAID)
                    .orElse(true);
            if (paid || properties.queryProblem() != null) {
                return false;
            }
            LocalDateTime recent = AppTime.now().minus(MIN_BETWEEN_REFRESHES);
            for (MercadoPagoOrderEntity known : checkouts.findKnownByOrder(orderId)) {
                boolean closed = known.getMpStatus() != null && FINAL_WITHOUT_PAYMENT.contains(known.getMpStatus());
                if (closed || known.getUpdatedAt().isAfter(recent)) {
                    continue;
                }
                try {
                    processor.process(known.getMpOrderId());
                } catch (MercadoPagoUnavailableException e) {
                    log.warn("No se pudo actualizar el pago del pedido {} ({})", orderId, e.getReason());
                }
            }
            forget();
            return checkouts.findKnownByOrder(orderId).stream()
                    .anyMatch(known -> "processing".equals(known.getMpStatus()));
        } finally {
            forget();
        }
    }

    /** Vencimiento: solo con la certeza de que Mercado Pago no tiene ni puede recibir el dinero. */
    public boolean mayCancel(UUID orderId) {
        boolean waiting = checkouts.findKnownByOrder(orderId).stream().anyMatch(known ->
                ("processing".equals(known.getMpStatus()) || "action_required".equals(known.getMpStatus()))
                        && known.getUpdatedAt().isAfter(AppTime.now().minus(RECHECK)));
        if (waiting) {
            return false;
        }
        try {
            resolve(orderId, checkout -> false);
            return true;
        } catch (BusinessRuleException e) {
            log.info("El pedido {} vencio pero su pago en Mercado Pago no esta cerrado: no se cancela", orderId);
            return false;
        } finally {
            forget();
        }
    }

    /** El vencimiento no pudo cancelar: pasado un tiempo, el personal tiene que enterarse. */
    public void reportRetained(UUID orderId) {
        processor.reportRetained(orderId);
    }

    private void resolve(UUID orderId, Predicate<MercadoPagoOrderEntity> reusable) {
        // Un pedido pagado o cancelado ya no admite cambios: el servicio responde sin consultar a nadie.
        boolean pending = orders.findByExternalId(orderId)
                .map(order -> order.getStatus() == OrderStatus.PENDING_PAYMENT)
                .orElse(false);
        if (!pending) {
            return;
        }
        try {
            for (MercadoPagoOrderEntity known : checkouts.findKnownByOrder(orderId)) {
                if (known.getMpStatus() == null || !FINAL_WITHOUT_PAYMENT.contains(known.getMpStatus())) {
                    settle(known, reusable);
                }
            }
            forget();
            // Lo que no se pudo consultar (una order que se esta creando) se decide con la base.
            gate.requireResolved(orderId, reusable);
        } catch (MercadoPagoUnavailableException e) {
            log.warn("No se pudo confirmar el estado en Mercado Pago del pedido {} ({})", orderId, e.getReason());
            throw new BusinessRuleException(UNREACHABLE);
        }
    }

    private void settle(MercadoPagoOrderEntity known, Predicate<MercadoPagoOrderEntity> reusable) {
        MercadoPagoVerdict verdict = processor.process(known.getMpOrderId());
        switch (verdict) {
            case CLOSED -> {
            }
            case OPEN -> {
                if (!reusable.test(known) && !processor.cancelAndConfirm(known.getMpOrderId())) {
                    throw new BusinessRuleException(MercadoPagoAttemptGate.PENDING);
                }
            }
            case PAID, PAID_NOT_APPLIED -> throw new BusinessRuleException(MercadoPagoAttemptGate.PAID);
            default -> throw new BusinessRuleException(MercadoPagoAttemptGate.PENDING);
        }
    }

    /**
     * Las lecturas de aca quedan en la sesion de JPA (la peticion web la comparte). Se descartan para que lo que sigue,
     * sobre todo lo que se bloquea para modificar, se vuelva a leer de la base.
     */
    private void forget() {
        entityManager.clear();
    }

    private boolean mayAct(UUID orderId, String username, boolean anyOwner) {
        return orders.findOwnerEmailByExternalId(orderId)
                .map(owner -> anyOwner || owner.equals(username))
                .orElse(false);
    }

    private boolean isExpired(UUID orderId) {
        return orders.findByExternalId(orderId)
                .map(OrderEntity::getExpiresAt)
                .map(deadline -> !AppTime.now().isBefore(deadline))
                .orElse(false);
    }
}
