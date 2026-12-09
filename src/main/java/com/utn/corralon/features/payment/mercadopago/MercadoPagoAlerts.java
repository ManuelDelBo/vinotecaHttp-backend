package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.notifications.entity.NotificationEntity;
import com.utn.corralon.features.notifications.enums.NotificationType;
import com.utn.corralon.features.notifications.repository.NotificationRepository;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.payment.service.TransferMessage;
import com.utn.corralon.features.user.repository.UserRepository;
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
        String message = "Pedido " + TransferMessage.orderNumber(order.getExternalId()) + ": " + text;
        if (message.length() > MAX_MESSAGE) {
            message = message.substring(0, MAX_MESSAGE);
        }
        int sequence = key.hashCode();
        String saved = message;

        userRepository.findActiveByRoles(List.of(Roles.ROLE_ADMIN, Roles.ROLE_EMPLOYEE)).forEach(user -> {
            if (!notificationRepository.existsByUser_IdAndTypeAndOrder_IdAndEventSeq(
                    user.getId(), NotificationType.PAYMENT_ALERT, order.getId(), sequence)) {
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
