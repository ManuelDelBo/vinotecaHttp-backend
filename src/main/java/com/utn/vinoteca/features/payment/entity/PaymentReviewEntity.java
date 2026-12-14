package com.utn.vinoteca.features.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Quien confirmo o rechazo una transferencia, cuando y por que. Solo se agregan filas. El revisor se guarda copiado (sin
 * clave foranea) para que el registro sobreviva a la baja de su cuenta.
 */
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "payment_reviews")
public class PaymentReviewEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false)
    private PaymentEntity payment;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 16)
    private ReviewDecision decision;

    @Column(name = "reason", length = 255)
    private String reason;

    @Column(name = "reviewer_user_id", nullable = false)
    private Long reviewerUserId;

    @Column(name = "reviewer_name", nullable = false, length = 255)
    private String reviewerName;

    @Column(name = "reviewed_at", nullable = false)
    private LocalDateTime reviewedAt;

    /** Aviso del cliente que se estaba revisando; NULL si se resolvio sin aviso. */
    @Column(name = "declared_at")
    private LocalDateTime declaredAt;
}
