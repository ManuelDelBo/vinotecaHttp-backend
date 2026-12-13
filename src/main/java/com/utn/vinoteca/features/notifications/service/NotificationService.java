package com.utn.vinoteca.features.notifications.service;

import com.utn.vinoteca.features.notifications.dto.CustomerNotificationDTO;
import com.utn.vinoteca.features.notifications.dto.CustomerNotificationPageDTO;
import com.utn.vinoteca.features.notifications.enums.NotificationType;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.exception.UnauthorizedException;
import com.utn.vinoteca.features.notifications.dto.NotificationRequestDTO;
import com.utn.vinoteca.features.notifications.dto.NotificationResponseDTO;
import com.utn.vinoteca.features.notifications.entity.NotificationEntity;
import com.utn.vinoteca.features.notifications.mapper.NotificationMapper;
import com.utn.vinoteca.features.notifications.repository.NotificationRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class NotificationService implements INotificationService {

    private final NotificationRepository notificationRepository;
    private final NotificationMapper notificationMapper;
    private final UserRepository userRepository; // Necesario para buscar el usuario en create

    @Override
    @Transactional
    public NotificationResponseDTO create(NotificationRequestDTO dto) {
        UserEntity user = userRepository.findByExternalId(dto.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: ", dto.getUserId()));

        NotificationEntity notification = notificationMapper.toEntity(dto);
        notification.setUser(user);
        notification.setOrder(null);
        notification.setCreatedAt(AppTime.now());
        notification.setRead(false); // Por defecto, una notificacion se crea como no leida

        NotificationEntity savedNotification = notificationRepository.save(notification);
        return notificationMapper.toResponse(savedNotification);
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationResponseDTO> getAllByUserId(UUID userId, String username) {
        requireSelf(userId, username);

        // Los avisos internos de compras solo salen por la campanita del personal, que exige PAYMENT_CONFIRM.
        return notificationRepository.findAllByUser_ExternalIdOrderByCreatedAtDesc(userId).stream()
                .filter(notification -> notification.getOrder() == null
                        || !NotificationType.STAFF_TYPES.contains(notification.getType()))
                .map(notificationMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional
    public NotificationResponseDTO markAsRead(UUID notificationExternalId, String username) {
        NotificationEntity notification = notificationRepository.findByExternalId(notificationExternalId)
                // Una ajena responde igual que una inexistente: no revela que existe.
                .filter(found -> found.getUser().getEmail().equals(username))
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found with ID: ", notificationExternalId));

        notification.setRead(true);
        NotificationEntity updatedNotification = notificationRepository.save(notification);
        return notificationMapper.toResponse(updatedNotification);
    }

    @Override
    @Transactional
    public void delete(UUID notificationExternalId, String username) {
        NotificationEntity notification = notificationRepository.findByExternalId(notificationExternalId)
                .filter(found -> found.getUser().getEmail().equals(username))
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found with ID: ", notificationExternalId));
        if (notification.getOrder() != null) {
            throw new BusinessRuleException("Los avisos de compras se conservan: marcalos como leídos.");
        }
        notificationRepository.delete(notification);
    }

    @Override
    @Transactional
    public void markAllAsReadByUserId(UUID userId, String username) {
        requireSelf(userId, username);

        List<NotificationEntity> notifications = notificationRepository.findAllByUser_ExternalIdOrderByCreatedAtDesc(userId);
        notifications.forEach(notification -> notification.setRead(true));
        notificationRepository.saveAll(notifications);
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerNotificationPageDTO getMine(String username, int page, int size) {
        var found = notificationRepository.findOfCustomer(username, NotificationType.STAFF_TYPES,
                org.springframework.data.domain.PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50)));

        return new CustomerNotificationPageDTO(
                found.getContent().stream()
                        .map(n -> new CustomerNotificationDTO(n.getExternalId(), n.getType(), n.getType().title(),
                                n.getMessage(), n.getCreatedAt(), n.getRead(),
                                n.getOrder() == null ? null : n.getOrder().getExternalId()))
                        .toList(),
                found.getNumber(), found.getTotalPages(), found.getTotalElements(),
                notificationRepository.countByUser_EmailAndTypeNotInAndReadFalse(username, NotificationType.STAFF_TYPES));
    }

    @Override
    @Transactional
    public void markMineAsRead(String username) {
        notificationRepository.markCustomerNotificationsRead(username, NotificationType.STAFF_TYPES);
    }

    /** Cada usuario consulta y marca solamente sus propias notificaciones. */
    private void requireSelf(UUID userId, String username) {
        UserEntity user = userRepository.findByExternalId(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: ", userId));

        if (!user.getEmail().equals(username)) {
            throw new UnauthorizedException("You can only access your own notifications");
        }
    }
}
