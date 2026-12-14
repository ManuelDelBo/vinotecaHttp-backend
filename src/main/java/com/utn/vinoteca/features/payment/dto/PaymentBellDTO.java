package com.utn.vinoteca.features.payment.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Lo que muestra la campanita. Las listas traen las primeras; los contadores, el total. */
public record PaymentBellDTO(
        long pendingCount,
        List<PendingTransfer> pending,
        long unreadCount,
        List<Purchase> purchases,
        long caseCount,
        List<MercadoPagoCaseDTO> cases,
        long alertCount,
        List<PaymentAlertDTO> alerts
) {
    public record PendingTransfer(UUID orderId, String orderNumber, String customer, BigDecimal amount,
                                  LocalDateTime declaredAt, LocalDateTime expiresAt) {
    }

    public record Purchase(UUID notificationId, UUID orderId, String orderNumber, BigDecimal amount,
                           LocalDateTime confirmedAt, boolean read) {
    }
}
