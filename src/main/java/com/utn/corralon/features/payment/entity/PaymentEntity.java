package com.utn.corralon.features.payment.entity;


import com.utn.corralon.features.order.entity.OrderEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "payments")
public class PaymentEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "externalId", nullable = false, unique = true, updatable = false)
    @UuidGenerator
    private UUID externalId = UUID.randomUUID();

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    private OrderEntity order;

    @Column(name = "payment_method", nullable = false)
    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;

    @Column(name="amount",nullable = false,precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name="status",nullable = false)
    @Enumerated(EnumType.STRING)
    private PaymentStatus paymentStatus;

    @Column(name="created_at", nullable = false)
    private LocalDateTime createdAt;

    /**
     * Cuando el pago quedo APROBADO (hora de Argentina). Es la fecha de referencia de las ventas. NULL: nunca aprobado.
     * No cambia despues: ni una segunda aprobacion ni un cambio posterior de estado la reemplazan.
     */
    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "approved_at_source", length = 32)
    private ApprovalDateSource approvedAtSource;

    @Embedded
    private TransferAccount transferAccount;

    /**
     * Cuando el cliente declaro haber transferido. No confirma nada: el pago sigue PENDING. Mientras esta, no se puede
     * cambiar de medio. NULL: no lo declaro.
     */
    @Column(name = "transfer_declared_at")
    private LocalDateTime transferDeclaredAt;

    /** Ultima vez que el cliente dio de baja un intento de transferencia pendiente. */
    @Column(name = "transfer_cancelled_at")
    private LocalDateTime transferCancelledAt;

    /**
     * El cliente aviso que transfirio y nadie lo resolvio todavia. El aviso solo se puede hacer dentro del plazo, asi que
     * mientras dure no vence solo: lo resuelve una persona, aunque la revise despues.
     */
    public boolean isAwaitingReview() {
        return paymentMethod == PaymentMethod.TRANSFER && paymentStatus == PaymentStatus.PENDING
                && transferDeclaredAt != null;
    }

    /** Unico camino para aprobar un pago. */
    public void approve(LocalDateTime at) {
        paymentStatus = PaymentStatus.APPROVED;
        if (approvedAt == null) {
            approvedAt = at;
            approvedAtSource = ApprovalDateSource.RECORDED;
        }
    }

}



