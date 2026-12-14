package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.notifications.entity.NotificationEntity;
import com.utn.vinoteca.features.notifications.enums.NotificationType;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.payment.dto.PaymentAlertDTO;
import com.utn.vinoteca.features.payment.dto.PaymentAlertPageDTO;
import com.utn.vinoteca.features.payment.service.TransferMessage;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Las alertas de pago que ve cada persona del personal. Solo lectura: marcarlas va por la campanita. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MercadoPagoAlertService {

    private static final int MAX_PAGE_SIZE = 50;

    private final NotificationRepository notifications;
    private final MercadoPagoOrderRepository checkouts;

    /** Primero las pendientes. */
    public PaymentAlertPageDTO page(String email, int page, int size) {
        var found = notifications.findByUser_EmailAndTypeOrderByReadAscCreatedAtDescIdDesc(email,
                NotificationType.PAYMENT_ALERT,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), MAX_PAGE_SIZE)));
        return new PaymentAlertPageDTO(found.getContent().stream().map(this::toDTO).toList(),
                found.getNumber(), found.getTotalPages(), found.getTotalElements());
    }

    public long unreadCount(String email) {
        return notifications.countByUser_EmailAndTypeAndReadFalse(email, NotificationType.PAYMENT_ALERT);
    }

    public List<PaymentAlertDTO> unread(String email, int limit) {
        return page(email, 0, limit).content().stream().filter(alert -> !alert.read()).toList();
    }

    private PaymentAlertDTO toDTO(NotificationEntity alert) {
        OrderEntity order = alert.getOrder();
        if (order == null) {
            return new PaymentAlertDTO(alert.getExternalId(), alert.getMessage(), alert.getCreatedAt(),
                    alert.getRead(), null, null, null, null, null, List.of());
        }
        List<PaymentAlertDTO.Attempt> attempts = checkouts.findKnownByOrder(order.getExternalId()).stream()
                .map(a -> new PaymentAlertDTO.Attempt(a.getMpOrderId(), a.getAmount(), a.getCurrency(),
                        a.getMpStatus(), a.getMpStatusDetail(), a.getUpdatedAt()))
                .toList();
        return new PaymentAlertDTO(alert.getExternalId(), alert.getMessage(), alert.getCreatedAt(), alert.getRead(),
                order.getExternalId(), TransferMessage.orderNumber(order.getExternalId()),
                (order.getUser().getName() + " " + order.getUser().getLastName()).trim(), order.getUser().getEmail(),
                order.getStatus(), attempts);
    }
}
