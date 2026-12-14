package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.notifications.entity.NotificationEntity;
import com.utn.vinoteca.features.notifications.enums.NotificationType;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.payment.service.TransferMessage;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Alertas internas para el personal (PAYMENT_ALERT). Cada alerta se identifica con una clave: repetir el mismo aviso
 * (reintento del webhook, conciliacion) no la duplica. Los mensajes no llevan datos personales ni secretos.
 */
@Component
@RequiredArgsConstructor
public class MercadoPagoAlerts {

    private static final int MAX_MESSAGE = 600;

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;

    /** Debe llamarse dentro de una transaccion. */
    public void alert(OrderEntity order, String key, String text) {
        save(order, key, "Pedido " + TransferMessage.orderNumber(order.getExternalId()) + ": " + text);
    }

    /**
     * Para lo que no se puede asociar a ningun pedido. Sin pedido la base no impide repetirla: quien llama tiene que
     * hacerlo de a uno y confirmar la transaccion antes de dejar pasar al siguiente.
     */
    public void unassociated(String key, String text) {
        save(null, key, text);
    }

    /** Lo que ya se resolvio deja de figurar como pendiente. Debe llamarse dentro de una transaccion. */
    public void resolve(OrderEntity order, String... keys) {
        notificationRepository.markAlertsRead(NotificationType.PAYMENT_ALERT, order.getId(),
                java.util.Arrays.stream(keys).map(String::hashCode).toList());
    }

    /** Las alertas de un cobro que esperaba una decision. */
    public void resolveCharge(OrderEntity order, String mpPaymentId) {
        resolve(order, "LATE:" + mpPaymentId, "DOUBLE:" + mpPaymentId, "OTHER-METHOD:" + mpPaymentId,
                "AMOUNT:" + mpPaymentId, "RETURNED:" + mpPaymentId);
    }

    private void save(OrderEntity order, String key, String text) {
        String message = text;
        if (message.length() > MAX_MESSAGE) {
            message = message.substring(0, MAX_MESSAGE);
        }
        int sequence = key.hashCode();
        String saved = message;
        Long orderId = order == null ? null : order.getId();

        userRepository.findActiveByRoles(List.of(Roles.ROLE_ADMIN, Roles.ROLE_EMPLOYEE)).forEach(user -> {
            if (!notificationRepository.existsByUser_IdAndTypeAndOrder_IdAndEventSeq(
                    user.getId(), NotificationType.PAYMENT_ALERT, orderId, sequence)) {
                notificationRepository.save(NotificationEntity.builder()
                        .user(user)
                        .order(order)
                        .type(NotificationType.PAYMENT_ALERT)
                        .message(saved)
                        .eventSeq(sequence)
                        .createdAt(AppTime.now())
                        .read(false)
                        .build());
            }
        });
    }
}
