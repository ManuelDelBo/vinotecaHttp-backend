package com.utn.vinoteca.features.payment.service;

import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptGate;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoCaseService;
import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.notifications.enums.NotificationType;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.notifications.service.INotificationService;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.dto.PaymentBellDTO;
import com.utn.vinoteca.features.payment.dto.PaymentOperationDTO;
import com.utn.vinoteca.features.payment.dto.PaymentPageDTO;
import com.utn.vinoteca.features.payment.entity.*;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.payment.repository.PaymentReviewRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Revision manual de transferencias, historial y campanita. Todo es para el personal (PAYMENT_CONFIRM). */
@Service
@RequiredArgsConstructor
@Transactional
public class PaymentManagementService {

    private static final int BELL_SIZE = 10;
    private static final Set<String> HISTORY_STATES = Set.of("APPROVED", "REJECTED", "CANCELLED", "EXPIRED");

    private final PaymentRepository paymentRepository;
    private final PaymentReviewRepository reviewRepository;
    private final OrderRepository orderRepository;
    private final NotificationRepository notificationRepository;
    private final INotificationService notificationService;
    private final UserRepository userRepository;
    private final IPaymentService paymentService;
    private final CustomerNotifier customerNotifier;
    private final MercadoPagoAttemptGate mercadoPagoGate;
    private final MercadoPagoCaseService mercadoPagoCases;
    private final com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAlertService mercadoPagoAlerts;

    @Transactional(readOnly = true)
    public PaymentBellDTO bell(String email) {
        List<PaymentBellDTO.PendingTransfer> pending = paymentRepository
                .findDeclaredTransfers(PageRequest.of(0, BELL_SIZE)).stream()
                .map(p -> new PaymentBellDTO.PendingTransfer(p.getOrder().getExternalId(),
                        number(p.getOrder()), name(p.getOrder().getUser()), p.getAmount(),
                        p.getTransferDeclaredAt(), p.getOrder().getExpiresAt()))
                .toList();

        List<PaymentBellDTO.Purchase> purchases = notificationRepository
                .findOrderNotifications(email, NotificationType.ORDER_CONFIRMED, PageRequest.of(0, BELL_SIZE)).stream()
                .map(n -> {
                    PaymentEntity payment = findPayment(n.getOrder().getExternalId());
                    return new PaymentBellDTO.Purchase(n.getExternalId(), n.getOrder().getExternalId(),
                            number(n.getOrder()), payment.getAmount(), payment.getApprovedAt(), n.getRead());
                })
                .toList();

        var cases = mercadoPagoCases.open();

        return new PaymentBellDTO(paymentRepository.countDeclaredTransfers(), pending,
                notificationRepository.countByUser_EmailAndTypeAndReadFalseAndOrderNotNull(
                        email, NotificationType.ORDER_CONFIRMED),
                purchases, cases.size(), cases.stream().limit(BELL_SIZE).toList(),
                mercadoPagoAlerts.unreadCount(email), mercadoPagoAlerts.unread(email, BELL_SIZE));
    }

    public void markRead(UUID notificationId, String email) {
        notificationService.markAsRead(notificationId, email);
    }

    public void markAllRead(String email) {
        notificationRepository.markOrderNotificationsRead(email, NotificationType.ORDER_CONFIRMED);
    }

    @Transactional(readOnly = true)
    public PaymentPageDTO pending(int page, int size) {
        return toPage(paymentRepository.findPendingTransfers(pageable(page, size)));
    }

    @Transactional(readOnly = true)
    public PaymentPageDTO history(String state, int page, int size) {
        if (state != null && !HISTORY_STATES.contains(state)) {
            throw new BusinessRuleException("Estado de pago desconocido");
        }
        return toPage(paymentRepository.findHistory(state, pageable(page, size)));
    }

    /** Todas las resoluciones, aunque despues el pago haya cambiado de estado. */
    @Transactional(readOnly = true)
    public com.utn.vinoteca.features.payment.dto.PaymentEventPageDTO events(ReviewDecision decision, int page, int size) {
        Page<PaymentReviewEntity> events = reviewRepository.findEvents(decision, pageable(page, size));
        return new com.utn.vinoteca.features.payment.dto.PaymentEventPageDTO(events.getContent().stream().map(r -> {
            PaymentEntity payment = r.getPayment();
            OrderEntity order = payment.getOrder();
            return new com.utn.vinoteca.features.payment.dto.PaymentEventDTO(r.getId(), order.getExternalId(),
                    number(order), name(order.getUser()), payment.getAmount(), r.getDecision(), r.getReason(),
                    r.getReviewerName(), r.getReviewedAt(), r.getDeclaredAt(), state(payment));
        }).toList(), events.getNumber(), events.getTotalPages(), events.getTotalElements());
    }

    @Transactional(readOnly = true)
    public PaymentOperationDTO detail(UUID orderId) {
        PaymentEntity payment = findPayment(orderId);
        List<PaymentOperationDTO.Review> reviews = reviewRepository.findByPaymentIdOrderByIdDesc(payment.getId()).stream()
                .map(r -> new PaymentOperationDTO.Review(r.getDecision(), r.getReason(), r.getReviewerName(),
                        r.getReviewedAt(), r.getDeclaredAt()))
                .toList();
        return toDTO(payment, reviews);
    }

    public PaymentOperationDTO confirm(UUID orderId, String reviewerEmail) {
        PaymentEntity payment = lockResolvable(orderId);
        LocalDateTime declaredAt = payment.getTransferDeclaredAt();
        mercadoPagoGate.requireNoCharge(orderId);

        if (paymentService.approve(orderId) != PaymentResolution.APPLIED) {
            throw new BusinessRuleException("El pedido ya no admite la confirmación.");
        }

        record(payment, ReviewDecision.CONFIRMED, null, declaredAt, reviewerEmail);
        return detail(orderId);
    }

    public PaymentOperationDTO reject(UUID orderId, String reason, String reviewerEmail) {
        PaymentEntity payment = lockResolvable(orderId);
        record(payment, ReviewDecision.REJECTED, reason.trim(), payment.getTransferDeclaredAt(), reviewerEmail);

        // El pedido sigue pendiente con su stock: el cliente puede volver a elegir como pagar. Sin el aviso, si el plazo
        // ya paso, el proceso de vencimiento lo cancela.
        payment.setPaymentStatus(PaymentStatus.REJECTED);
        payment.setTransferDeclaredAt(null);
        payment.setTransferCancelledAt(null);
        paymentRepository.save(payment);

        OrderEntity order = payment.getOrder();
        customerNotifier.paymentRejected(order, reason.trim(),
                (int) reviewRepository.countByPayment_IdAndDecision(payment.getId(), ReviewDecision.REJECTED),
                order.getExpiresAt() == null || AppTime.now().isBefore(order.getExpiresAt()));

        return detail(orderId);
    }

    /** Bloquea el pedido: dos personas (o el vencimiento) no pueden resolver a la vez. */
    private PaymentEntity lockResolvable(UUID orderId) {
        orderRepository.findByExternalIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos el pedido: ", orderId));
        PaymentEntity payment = findPayment(orderId);

        if (!resolvable(payment)) {
            throw new BusinessRuleException(
                    "Este pago ya no está pendiente: se resolvió, se canceló o venció. Actualizá la pantalla.");
        }
        return payment;
    }

    private boolean resolvable(PaymentEntity payment) {
        OrderEntity order = payment.getOrder();
        boolean inTime = order.getExpiresAt() == null || AppTime.now().isBefore(order.getExpiresAt());

        return payment.getPaymentMethod() == PaymentMethod.TRANSFER
                && payment.getPaymentStatus() == PaymentStatus.PENDING
                && order.getStatus() == OrderStatus.PENDING_PAYMENT
                && (inTime || payment.isAwaitingReview());
    }

    private void record(PaymentEntity payment, ReviewDecision decision, String reason, LocalDateTime declaredAt,
                        String reviewerEmail) {
        UserEntity reviewer = userRepository.findByEmail(reviewerEmail)
                .orElseThrow(() -> new BusinessRuleException("No se pudo identificar quién revisa."));

        reviewRepository.save(PaymentReviewEntity.builder()
                .payment(payment)
                .decision(decision)
                .reason(reason)
                .reviewerUserId(reviewer.getId())
                .reviewerName(name(reviewer))
                .reviewedAt(AppTime.now())
                .declaredAt(declaredAt)
                .build());
    }

    private PaymentEntity findPayment(UUID orderId) {
        return paymentRepository.findByOrder_ExternalId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos el pago del pedido: ", orderId));
    }

    private PaymentPageDTO toPage(Page<PaymentEntity> page) {
        return new PaymentPageDTO(page.getContent().stream().map(p -> toDTO(p, List.of())).toList(),
                page.getNumber(), page.getTotalPages(), page.getTotalElements());
    }

    private PaymentOperationDTO toDTO(PaymentEntity payment, List<PaymentOperationDTO.Review> reviews) {
        OrderEntity order = payment.getOrder();
        return new PaymentOperationDTO(order.getExternalId(), number(order), name(order.getUser()),
                order.getUser().getEmail(), payment.getPaymentMethod(), payment.getAmount(), state(payment),
                payment.getCreatedAt(), payment.getTransferDeclaredAt(), order.getExpiresAt(), payment.getApprovedAt(),
                resolvable(payment), order.getCancelledAt(), order.getCancellationReason(), reviews);
    }

    private static String state(PaymentEntity payment) {
        if (payment.getPaymentStatus() == PaymentStatus.APPROVED) {
            return "APPROVED";
        }
        OrderEntity order = payment.getOrder();
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return "EXPIRED".equals(order.getCancellationReason()) ? "EXPIRED" : "CANCELLED";
        }
        if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
            return "PENDING";
        }
        return payment.getTransferCancelledAt() != null ? "CANCELLED" : "REJECTED";
    }

    private static PageRequest pageable(int page, int size) {
        return PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50));
    }

    private static String number(OrderEntity order) {
        return TransferMessage.orderNumber(order.getExternalId());
    }

    private static String name(UserEntity user) {
        return (user.getName() + " " + user.getLastName()).trim();
    }
}
