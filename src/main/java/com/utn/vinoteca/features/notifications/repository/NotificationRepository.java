package com.utn.vinoteca.features.notifications.repository;

import com.utn.vinoteca.features.notifications.entity.NotificationEntity;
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

    boolean existsByUser_IdAndType(Long userId, com.utn.vinoteca.features.notifications.enums.NotificationType type);

    boolean existsByUser_IdAndTypeAndOrder_IdAndEventSeq(
            Long userId, com.utn.vinoteca.features.notifications.enums.NotificationType type, Long orderId, int eventSeq);

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT n FROM NotificationEntity n LEFT JOIN FETCH n.order "
                    + "WHERE n.user.email = :email AND n.type NOT IN :excluded ORDER BY n.createdAt DESC, n.id DESC",
            countQuery = "SELECT COUNT(n) FROM NotificationEntity n WHERE n.user.email = :email AND n.type NOT IN :excluded")
    org.springframework.data.domain.Page<NotificationEntity> findOfCustomer(
            String email, java.util.Collection<com.utn.vinoteca.features.notifications.enums.NotificationType> excluded,
            org.springframework.data.domain.Pageable pageable);

    long countByUser_EmailAndTypeNotInAndReadFalse(
            String email, java.util.Collection<com.utn.vinoteca.features.notifications.enums.NotificationType> excluded);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("UPDATE NotificationEntity n SET n.read = true WHERE n.read = false "
            + "AND n.type NOT IN :excluded AND n.user.id IN (SELECT u.id FROM UserEntity u WHERE u.email = :email)")
    int markCustomerNotificationsRead(
            String email, java.util.Collection<com.utn.vinoteca.features.notifications.enums.NotificationType> excluded);

    /** Alertas de pago de una persona del personal: primero las pendientes, de la mas nueva a la mas vieja. */
    org.springframework.data.domain.Page<com.utn.vinoteca.features.notifications.entity.NotificationEntity>
    findByUser_EmailAndTypeOrderByReadAscCreatedAtDescIdDesc(
            String email, com.utn.vinoteca.features.notifications.enums.NotificationType type,
            org.springframework.data.domain.Pageable pageable);

    long countByUser_EmailAndTypeAndReadFalse(
            String email, com.utn.vinoteca.features.notifications.enums.NotificationType type);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("UPDATE NotificationEntity n SET n.read = true WHERE n.read = false "
            + "AND n.type = :type AND n.order.id = :orderId AND n.eventSeq IN :sequences")
    int markAlertsRead(com.utn.vinoteca.features.notifications.enums.NotificationType type, Long orderId,
                       java.util.Collection<Integer> sequences);

    /** Los avisos de un pedido de ciertos tipos, de cualquier usuario. */
    java.util.List<com.utn.vinoteca.features.notifications.entity.NotificationEntity> findByOrder_IdAndTypeIn(
            Long orderId, java.util.Collection<com.utn.vinoteca.features.notifications.enums.NotificationType> types);

    void deleteAllByUser_ExternalId(UUID userExternalId); // Para marcar todas como leidas o eliminarlas

    @org.springframework.data.jpa.repository.Query("SELECT n FROM NotificationEntity n JOIN FETCH n.order "
            + "WHERE n.user.email = :email AND n.type = :type ORDER BY n.id DESC")
    java.util.List<com.utn.vinoteca.features.notifications.entity.NotificationEntity> findOrderNotifications(
            String email, com.utn.vinoteca.features.notifications.enums.NotificationType type,
            org.springframework.data.domain.Pageable pageable);

    long countByUser_EmailAndTypeAndReadFalseAndOrderNotNull(
            String email, com.utn.vinoteca.features.notifications.enums.NotificationType type);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("UPDATE NotificationEntity n SET n.read = true WHERE n.read = false "
            + "AND n.type = :type AND n.order IS NOT NULL "
            + "AND n.user.id IN (SELECT u.id FROM UserEntity u WHERE u.email = :email)")
    int markOrderNotificationsRead(String email, com.utn.vinoteca.features.notifications.enums.NotificationType type);
}
