package com.utn.vinoteca.features.order.service;

import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import com.utn.vinoteca.features.payment.entity.PaymentReviewEntity;
import com.utn.vinoteca.features.payment.entity.ReviewDecision;
import com.utn.vinoteca.features.payment.repository.PaymentReviewRepository;
import com.utn.vinoteca.features.user.repository.UserRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptGate;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.CancellationReason;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.mapper.OrderMapper;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.orderItem.entity.OrderItemEntity;
import com.utn.vinoteca.features.stockMovement.service.IStockService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderLifecycleService implements IOrderLifecycleService {

    private final OrderRepository orderRepository;
    private final IStockService stockService;
    private final IEmailService emailService;
    private final OrderMapper orderMapper;
    private final PaymentRepository paymentRepository;
    private final PaymentReviewRepository reviewRepository;
    private final UserRepository userRepository;
    private final CustomerNotifier customerNotifier;
    private final MercadoPagoAttemptGate mercadoPagoGate;

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderEntity cancelPendingOrder(UUID externalId,
                                          CancellationReason reason,
                                          Long actorUserId) {

        return cancelPendingOrder(externalId, reason, actorUserId, null);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OrderEntity cancelPendingOrder(UUID externalId,
                                          CancellationReason reason,
                                          Long actorUserId,
                                          String note) {

        OrderEntity order = lockOrder(externalId);
        ensureCancellable(order);
        applyCancellation(order, reason, actorUserId, AppTime.now(), note);
        return order;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean expireIfDue(UUID externalId, LocalDateTime referenceTime) {

        OrderEntity order = lockOrder(externalId);

        // Revalidacion bajo lock: otro proceso pudo haber pagado o cancelado
        // el pedido mientras el scheduler lo recolectaba.
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            return false;
        }

        if (order.getExpiresAt() == null
                || referenceTime.isBefore(order.getExpiresAt())) {
            return false;
        }

        // Transferencia avisada dentro del plazo: espera la revision del personal, no vence sola.
        if (isAwaitingReview(order)) {
            return false;
        }

        // Con un intento de Mercado Pago sin resolver el dinero puede haber llegado: no vence.
        if (!mercadoPagoGate.isResolved(externalId)) {
            return false;
        }

        applyCancellation(order, CancellationReason.EXPIRED, null, referenceTime, null);
        return true;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancelLockedOrder(OrderEntity order,
                                  CancellationReason reason,
                                  Long actorUserId) {

        ensureCancellable(order);
        applyCancellation(order, reason, actorUserId, AppTime.now(), null);
    }

    private boolean isAwaitingReview(OrderEntity order) {
        return paymentRepository.findByOrder_ExternalId(order.getExternalId())
                .filter(PaymentEntity::isAwaitingReview)
                .isPresent();
    }

    /**
     * Deja la cancelacion del personal en el historial del pago cuando habia una transferencia avisada o ya revisada.
     * El pedido esta bloqueado y una orden cancelada no se vuelve a cancelar: queda un solo registro.
     */
    private void recordStaffCancellation(OrderEntity order, Long actorUserId, LocalDateTime cancelledAt, String note) {
        PaymentEntity payment = paymentRepository.findByOrder_ExternalId(order.getExternalId()).orElse(null);
        if (payment == null) {
            return;
        }

        boolean awaitingReview = payment.isAwaitingReview();
        if (!awaitingReview && reviewRepository.findByPaymentIdOrderByIdDesc(payment.getId()).isEmpty()) {
            return;
        }

        String text = note == null ? "" : note.trim();
        if (awaitingReview && text.isEmpty()) {
            throw new BusinessRuleException(
                    "El cliente avisó la transferencia: indicá el motivo de la cancelación desde la revisión del pago.");
        }

        UserEntity actor = actorUserId == null ? null : userRepository.findById(actorUserId).orElse(null);
        if (actor == null) {
            throw new BusinessRuleException("No se pudo identificar quién cancela.");
        }

        reviewRepository.save(PaymentReviewEntity.builder()
                .payment(payment)
                .decision(ReviewDecision.CANCELLED)
                .reason(text.isEmpty() ? displayReason(CancellationReason.ADMIN_CANCELLED) : text)
                .reviewerUserId(actor.getId())
                .reviewerName((actor.getName() + " " + actor.getLastName()).trim())
                .reviewedAt(cancelledAt)
                .declaredAt(payment.getTransferDeclaredAt())
                .build());
    }

    private OrderEntity lockOrder(UUID externalId) {
        return orderRepository.findByExternalIdForUpdate(externalId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No encontramos el pedido: ", externalId));
    }

    private void ensureCancellable(OrderEntity order) {
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new BadRequestException("El pedido ya está cancelado.");
        }

        if (order.getStatus() == OrderStatus.PAID) {
            throw new BusinessRuleException("Un pedido pagado no se puede cancelar.");
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessRuleException("Este pedido ya no está pendiente de pago.");
        }
    }

    private void applyCancellation(OrderEntity order,
                                   CancellationReason reason,
                                   Long actorUserId,
                                   LocalDateTime cancelledAt,
                                   String note) {

        if (reason == null) {
            throw new BusinessRuleException("Indicá el motivo de la cancelación.");
        }

        // Con dinero posiblemente en camino, el cliente no puede cancelar por su cuenta; el personal si.
        if (reason == CancellationReason.USER_CANCELLED && isAwaitingReview(order)) {
            throw new BusinessRuleException(
                    "Informaste la transferencia de este pedido. Para cancelarlo, comunicate con la vinoteca.");
        }

        // Ni el cliente ni el personal cancelan un pedido que Mercado Pago cobro o puede estar cobrando.
        mercadoPagoGate.requireResolved(order.getExternalId());

        // Antes de tocar el stock: si falta el motivo, no cambia nada.
        if (reason == CancellationReason.ADMIN_CANCELLED) {
            recordStaffCancellation(order, actorUserId, cancelledAt, note);
        }

        // Se restaura antes de marcar el pedido como cancelado. Si el stock
        // falla, la transaccion completa hace rollback y el pedido sigue
        // PENDING_PAYMENT para un nuevo intento.
        restoreStock(order, actorUserId, reason);

        order.setStatus(OrderStatus.CANCELLED);
        order.setCancellationReason(reason.name());
        order.setCancelledAt(cancelledAt);
        orderRepository.save(order);

        // El pago sin resolver deja de estar pendiente: no puede quedar uno abierto sobre un pedido cancelado.
        paymentRepository.findByOrder_ExternalId(order.getExternalId())
                .filter(payment -> payment.getPaymentStatus() == PaymentStatus.PENDING)
                .ifPresent(payment -> payment.setPaymentStatus(PaymentStatus.REJECTED));

        OrderResponseDTO orderDTO = orderMapper.toResponseDTO(order);

        emailService.sendOrderCancelledEmail(
                order.getUser().getEmail(),
                order.getUser().getName(),
                orderDTO,
                displayReason(reason)
        );

        if (reason == CancellationReason.EXPIRED) {
            customerNotifier.orderExpired(order);
        } else {
            customerNotifier.orderCancelled(order, displayReason(reason));
        }
    }

    private void restoreStock(OrderEntity order,
                              Long actorUserId,
                              CancellationReason reason) {

        List<OrderItemEntity> items = order.getItems();
        if (items == null) {
            return;
        }

        // Mismo orden de bloqueo que el checkout: evita deadlocks cuando una
        // cancelacion y una compra tocan las mismas variantes a la vez.
        stockService.lockVariantsForUpdate(items.stream()
                .map(item -> item.getProductVariant().getExternalId())
                .toList());

        for (OrderItemEntity item : items) {
            stockService.restoreStock(
                    item.getProductVariant().getExternalId(),
                    item.getQuantity(),
                    order.getId(),
                    item.getId(),
                    actorUserId,
                    "Stock restored by order cancellation: " + reason.name(),
                    item.getUnitCost(),
                    item.getUnitCostSource()
            );
        }
    }

    private String displayReason(CancellationReason reason) {
        return switch (reason) {
            // Texto que ve el cliente en el correo de cancelacion (en espanol).
            case EXPIRED -> "Venció el plazo para pagar el pedido.";
            case USER_CANCELLED -> "Cancelaste el pedido.";
            case ADMIN_CANCELLED -> "La tienda canceló el pedido.";
            case PAYMENT_REJECTED -> "No se pudo acreditar el pago.";
            case OTHER -> "El pedido fue cancelado.";
        };
    }
}
