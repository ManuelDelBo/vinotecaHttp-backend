package com.utn.corralon.features.notifications.dto;

import com.utn.corralon.features.notifications.enums.NotificationType;

import java.time.LocalDateTime;
import java.util.UUID;

/** Lo que ve el cliente de su aviso: sin datos de usuario ni internos. */
public record CustomerNotificationDTO(
        UUID id,
        NotificationType type,
        String title,
        String message,
        LocalDateTime createdAt,
        boolean read,
        UUID orderId
) {
}
