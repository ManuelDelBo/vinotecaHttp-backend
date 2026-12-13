package com.utn.vinoteca.features.notifications.entity;

import com.utn.vinoteca.features.notifications.enums.NotificationType;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.user.entity.UserEntity;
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
        name = "uk_notifications_event", columnNames = {"user_id", "type", "order_id", "event_seq"}))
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

    /** Pedido al que se refiere. Con pedido, la combinacion usuario, tipo, pedido y secuencia es unica. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private OrderEntity order;

    @Column(name = "message", nullable = false, length = 600)
    private String message;

    /** Distingue repeticiones legitimas del mismo evento sobre un pedido (un segundo rechazo). */
    @Column(name = "event_seq", nullable = false)
    private int eventSeq;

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
