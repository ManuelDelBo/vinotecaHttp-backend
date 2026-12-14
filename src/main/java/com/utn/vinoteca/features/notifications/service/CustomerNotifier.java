package com.utn.vinoteca.features.notifications.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.notifications.entity.NotificationEntity;
import com.utn.vinoteca.features.notifications.enums.NotificationType;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.service.TransferMessage;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Avisos internos del cliente. Se llama desde la operacion de negocio y escribe DESPUES de confirmarla, en su propia
 * transaccion: si la operacion se revierte no queda aviso, y si el aviso falla la compra o el pago no se alteran.
 */
@Slf4j
@Component
public class CustomerNotifier {

    private final NotificationRepository notifications;
    private final UserRepository users;
    private final OrderRepository orders;
    private final TransactionTemplate transaction;

    public CustomerNotifier(NotificationRepository notifications, UserRepository users, OrderRepository orders,
                            PlatformTransactionManager transactionManager) {
        this.notifications = notifications;
        this.users = users;
        this.orders = orders;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void accountCreated(UserEntity user) {
        send(user, null, NotificationType.USER_REGISTRATION, 0,
                "Tu cuenta fue creada correctamente. Ya podés disfrutar de nuestros productos y realizar tus compras.");
    }

    public void passwordChanged(UserEntity user) {
        send(user, null, NotificationType.PASSWORD_CHANGED, 0, "La contraseña de tu cuenta se modificó correctamente.");
    }

    public void orderCreated(OrderEntity order) {
        send(order, NotificationType.ORDER_CREATED, 0,
                "Tu pedido " + number(order) + " fue registrado correctamente. Podés consultar su estado desde tu cuenta.");
    }

    /** Pago aprobado y compra confirmada son el mismo momento para el cliente: un solo aviso. */
    public void purchaseConfirmed(OrderEntity order) {
        send(order, NotificationType.PURCHASE_CONFIRMED, 0,
                "Tu pago del pedido " + number(order) + " fue aprobado correctamente. ¡Gracias por tu compra!");
    }

    /**
     * Un cobro de Mercado Pago quedo esperando una decision. Usa ORDER_PREPARING, sin otro uso y con titulo neutro
     * ("Novedades de tu pedido"): un tipo propio exigiria cambiar la columna en la base. Un solo aviso por pedido.
     */
    public void paymentUnderReview(OrderEntity order, boolean verified) {
        send(order, NotificationType.ORDER_PREPARING, 0, (verified
                ? "Recibimos un pago de tu pedido " + number(order) + " y lo estamos revisando."
                : "Mercado Pago nos informó un cobro de tu pedido " + number(order) + " y lo estamos verificando.")
                + " No vuelvas a pagarlo: nos vamos a comunicar con vos cuando esté resuelto.");
    }

    /** {@code reason} es el texto publico de la cancelacion, nunca la nota interna del personal. */
    public void orderCancelled(OrderEntity order, String reason) {
        send(order, NotificationType.ORDER_CANCELLED, 0,
                "Tu pedido " + number(order) + " fue cancelado. " + reason);
    }

    public void orderExpired(OrderEntity order) {
        send(order, NotificationType.ORDER_EXPIRED, 0, "El plazo para pagar tu pedido " + number(order)
                + " venció. Podés consultar su estado desde tu cuenta.");
    }

    /**
     * El pedido cancelado volvio a estar vigente: el aviso de cancelacion o vencimiento queda como leido y aclarado, para
     * que no parezca actual. Debe llamarse dentro de la transaccion que lo reactiva.
     */
    public void orderReactivated(OrderEntity order) {
        notifications.findByOrder_IdAndTypeIn(order.getId(),
                        java.util.List.of(NotificationType.ORDER_CANCELLED, NotificationType.ORDER_EXPIRED))
                .forEach(notice -> {
                    String message = "Sin efecto: el pedido se reactivó. " + notice.getMessage();
                    notice.setMessage(message.length() > 600 ? message.substring(0, 600) : message);
                    notice.setRead(true);
                });
    }

    /** {@code attempt}: rechazos previos del pago. */
    public void transferDeclared(OrderEntity order, int attempt) {
        send(order, NotificationType.TRANSFER_DECLARED, attempt, "Recibimos tu aviso de pago del pedido " + number(order)
                + ". Está pendiente de revisión por nuestro equipo.");
    }

    public void paymentRejected(OrderEntity order, String reason, int attempt, boolean canPayAgain) {
        send(order, NotificationType.PAYMENT_REJECTED, attempt, "No pudimos confirmar el pago de tu pedido "
                + number(order) + ". Motivo: " + reason + (canPayAgain
                ? " — Entrá al pedido para elegir nuevamente cómo pagar."
                : " — El plazo de pago ya venció: consultá el estado del pedido."));
    }

    private void send(OrderEntity order, NotificationType type, int seq, String message) {
        send(order.getUser(), order, type, seq, message);
    }

    private void send(UserEntity user, OrderEntity order, NotificationType type, int seq, String message) {
        Long userId = user.getId();
        Long orderId = order == null ? null : order.getId();
        Runnable write = () -> write(userId, orderId, type, seq, message);

        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            write.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                write.run();
            }
        });
    }

    private void write(Long userId, Long orderId, NotificationType type, int seq, String message) {
        try {
            transaction.executeWithoutResult(status -> {
                if (!users.isVerifiedWithRole(userId, Roles.ROLE_CUSTOMER) || alreadySent(userId, orderId, type, seq)) {
                    return;
                }
                notifications.save(NotificationEntity.builder()
                        .user(users.getReferenceById(userId))
                        .order(orderId == null ? null : orders.getReferenceById(orderId))
                        .type(type)
                        .eventSeq(seq)
                        .message(message)
                        .createdAt(AppTime.now())
                        .read(false)
                        .build());
            });
        } catch (RuntimeException e) {
            log.warn("No se pudo registrar el aviso {} (pedido {}): {}", type, orderId, e.getClass().getSimpleName());
        }
    }

    private boolean alreadySent(Long userId, Long orderId, NotificationType type, int seq) {
        if (orderId != null) {
            return notifications.existsByUser_IdAndTypeAndOrder_IdAndEventSeq(userId, type, orderId, seq);
        }
        // La bienvenida es una sola; los cambios de contrasena son eventos distintos cada vez.
        return type == NotificationType.USER_REGISTRATION && notifications.existsByUser_IdAndType(userId, type);
    }

    private static String number(OrderEntity order) {
        return TransferMessage.orderNumber(order.getExternalId());
    }
}
