package com.utn.vinoteca.features.notifications.dto;

import java.util.List;

public record CustomerNotificationPageDTO(List<CustomerNotificationDTO> content, int page, int totalPages,
                                          long totalElements, long unreadCount) {
}
