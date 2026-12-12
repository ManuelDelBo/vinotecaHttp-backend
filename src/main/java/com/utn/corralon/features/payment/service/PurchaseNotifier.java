package com.utn.corralon.features.payment.service;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.notifications.entity.NotificationEntity;
import com.utn.corralon.features.notifications.enums.NotificationType;
import com.utn.corralon.features.notifications.repository.NotificationRepository;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Avisa al personal que una compra quedo pagada, sea cual sea el medio. Se llama dentro de la transaccion que aprueba el
 * pago (que ocurre una sola vez por pedido), asi que no duplica ni deja avisos de compras que no se confirmaron.
 */
@Component
@RequiredArgsConstructor
public class PurchaseNotifier {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;

    public void purchaseConfirmed(OrderEntity order) {
        userRepository.findActiveByRoles(List.of(Roles.ROLE_ADMIN, Roles.ROLE_EMPLOYEE)).forEach(user ->
                notificationRepository.save(NotificationEntity.builder()
                        .user(user)
                        .order(order)
                        .type(NotificationType.ORDER_CONFIRMED)
                        .message("Compra confirmada: pedido " + TransferMessage.orderNumber(order.getExternalId()))
                        .createdAt(AppTime.now())
                        .read(false)
                        .build()));
    }
}
