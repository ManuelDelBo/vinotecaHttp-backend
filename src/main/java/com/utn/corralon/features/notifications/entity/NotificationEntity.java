package com.utn.corralon.features.notifications.entity;

import com.utn.corralon.features.notifications.enums.NotificationType;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.user.entity.UserEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "notifications", uniqueConstraints = @UniqueConstraint(
        name = "uk_notifications_user_type_order", columnNames = {"user_id", "type", "order_id"}))
public class NotificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "externalId", nullable = false, unique = true, updatable = false)
    @UuidGenerator
    private UUID externalId = UUID.randomUUID();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    /** Pedido al que se refiere (compras confirmadas); la combinacion usuario, tipo y pedido es unica. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private OrderEntity order;

    @Column(name = "message", nullable = false)
    private String message;

    @Column(name="created_at",nullable = false)
    private LocalDateTime createdAt;

    @Column(name="is_read",nullable = false)
    private Boolean read;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false)
    private NotificationType type;

    @Builder.Default
    @Column(name = "sent", nullable = false)
    private Boolean sent = false;

}
