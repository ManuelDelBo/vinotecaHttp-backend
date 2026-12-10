package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.features.payment.entity.PaymentEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
import java.util.UUID;

/**
 * Cada order pedida a Mercado Pago para un pago. Hay a lo sumo una activa (CREATING, READY o UNCONFIRMED), y la base
 * tambien lo exige (V20). V20 tiene ademas las columnas que usaran los webhooks.
 */
@Entity
@Table(name = "mp_orders")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MercadoPagoOrderEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Tambien es la clave de idempotencia. */
    @Column(name = "externalId", nullable = false, unique = true, updatable = false)
    private UUID externalId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, updatable = false)
    private PaymentEntity payment;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private MercadoPagoOrderStatus status;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "external_reference", nullable = false, length = 64)
    private String externalReference;

    @Column(name = "mp_order_id", unique = true, length = 64)
    private String mpOrderId;

    @Column(name = "checkout_url", length = 500)
    private String checkoutUrl;

    /** Ultimo estado informado por Mercado Pago. */
    @Column(name = "mp_status", length = 32)
    private String mpStatus;

    @Column(name = "mp_status_detail", length = 64)
    private String mpStatusDetail;

    /** Ultima modificacion informada por Mercado Pago: una respuesta mas vieja que esta no cambia nada. */
    @Column(name = "mp_updated_at")
    private LocalDateTime mpUpdatedAt;

    /** Desde cuando esta en "processing". NULL: no lo esta. */
    @Column(name = "processing_since")
    private LocalDateTime processingSince;

    /** Cuando se aviso al personal que lleva demasiado procesandose (una sola vez). */
    @Column(name = "staff_alerted_at")
    private LocalDateTime staffAlertedAt;

    /** Duracion enviada: se repite tal cual junto con la clave de idempotencia. */
    @Column(name = "expiration_time", nullable = false, updatable = false, length = 32)
    private String expirationTime;

    /** Vencimiento del pedido cuando se pidio la order. */
    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    /** Hasta cuando se entrega el enlace: siempre antes que el pedido. */
    @Column(name = "mp_expires_at", nullable = false, updatable = false)
    private LocalDateTime mpExpiresAt;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
