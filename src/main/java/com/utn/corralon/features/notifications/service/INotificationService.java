package com.utn.corralon.features.notifications.service;

import com.utn.corralon.features.notifications.dto.NotificationRequestDTO;
import com.utn.corralon.features.notifications.dto.NotificationResponseDTO;

import java.util.List;
import java.util.UUID;

public interface INotificationService {
    NotificationResponseDTO create(NotificationRequestDTO dto);
    List<NotificationResponseDTO> getAllByUserId(UUID userId, String username);
    NotificationResponseDTO markAsRead(UUID notificationExternalId, String username);
    void delete(UUID notificationExternalId, String username);

    com.utn.corralon.features.notifications.dto.CustomerNotificationPageDTO getMine(String username, int page, int size);

    void markMineAsRead(String username);
    void markAllAsReadByUserId(UUID userId, String username);
}
