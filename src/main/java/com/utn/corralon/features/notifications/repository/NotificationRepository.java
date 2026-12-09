package com.utn.corralon.features.notifications.repository;

import com.utn.corralon.features.notifications.entity.NotificationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NotificationRepository extends JpaRepository<NotificationEntity, Long> {
    Optional<NotificationEntity> findByExternalId(UUID externalId);
    List<NotificationEntity> findAllByUser_ExternalIdOrderByCreatedAtDesc(UUID userExternalId);
    boolean existsByUser_ExternalId(UUID userExternalId);

    void deleteAllByUser_ExternalId(UUID userExternalId); // Para marcar todas como leidas o eliminarlas

    @org.springframework.data.jpa.repository.Query("SELECT n FROM NotificationEntity n JOIN FETCH n.order "
            + "WHERE n.user.email = :email AND n.type = :type ORDER BY n.id DESC")
    java.util.List<com.utn.corralon.features.notifications.entity.NotificationEntity> findOrderNotifications(
            String email, com.utn.corralon.features.notifications.enums.NotificationType type,
            org.springframework.data.domain.Pageable pageable);

    long countByUser_EmailAndTypeAndReadFalseAndOrderNotNull(
            String email, com.utn.corralon.features.notifications.enums.NotificationType type);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("UPDATE NotificationEntity n SET n.read = true WHERE n.read = false "
            + "AND n.type = :type AND n.order IS NOT NULL "
            + "AND n.user.id IN (SELECT u.id FROM UserEntity u WHERE u.email = :email)")
    int markOrderNotificationsRead(String email, com.utn.corralon.features.notifications.enums.NotificationType type);
}
