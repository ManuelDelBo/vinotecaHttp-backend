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

    /** Unico camino para aprobar un pago. */
    public void approve(LocalDateTime at) {
        paymentStatus = PaymentStatus.APPROVED;
        if (approvedAt == null) {
            approvedAt = at;
            approvedAtSource = ApprovalDateSource.RECORDED;
        }
    }

}



