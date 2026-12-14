package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Cada intento de pago que Mercado Pago informo dentro de una order. */
@Entity
@Table(name = "mp_transactions")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MercadoPagoTransactionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false)
    private PaymentEntity payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_row_id", nullable = false, updatable = false)
    private MercadoPagoOrderEntity order;

    @Column(name = "mp_payment_id", nullable = false, unique = true, updatable = false, length = 64)
    private String mpPaymentId;

    @Column(name = "status", nullable = false, length = 32)
    private String status;

    @Column(name = "status_detail", length = 64)
    private String statusDetail;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "paid_amount", precision = 19, scale = 2)
    private BigDecimal paidAmount;

    /** Un humano tiene que mirarlo: se cobro algo que no se pudo aplicar al pedido. */
    @Column(name = "requires_review", nullable = false)
    private boolean requiresReview;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
