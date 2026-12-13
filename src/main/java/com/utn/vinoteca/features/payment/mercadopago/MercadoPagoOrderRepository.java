package com.utn.vinoteca.features.payment.mercadopago;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MercadoPagoOrderRepository extends JpaRepository<MercadoPagoOrderEntity, Long> {

    List<MercadoPagoOrderEntity> findByPayment_IdAndStatusIn(Long paymentId, Collection<MercadoPagoOrderStatus> statuses);

    List<MercadoPagoOrderEntity> findByPayment_IdOrderById(Long paymentId);

    Optional<MercadoPagoOrderEntity> findByMpOrderId(String mpOrderId);

    /** Todos los intentos de un pedido, incluidos los reemplazados y los que no llegaron a Mercado Pago. */
    @Query("SELECT m FROM MercadoPagoOrderEntity m WHERE m.payment.order.externalId = :orderId ORDER BY m.id")
    List<MercadoPagoOrderEntity> findByOrder(@Param("orderId") java.util.UUID orderId);

    /** Las orders de un pedido que Mercado Pago ya conoce. */
    @Query("SELECT m FROM MercadoPagoOrderEntity m WHERE m.payment.order.externalId = :orderId AND m.mpOrderId IS NOT NULL "
            + "ORDER BY m.id")
    List<MercadoPagoOrderEntity> findKnownByOrder(@Param("orderId") java.util.UUID orderId);

    /**
     * Orders que todavia pueden cambiar: sin estado, abiertas o en proceso; las aprobadas o con contracargo solo
     * recientes (un reembolso posterior llega por aviso). Las mas desactualizadas primero.
     */
    @Query("SELECT m FROM MercadoPagoOrderEntity m WHERE m.mpOrderId IS NOT NULL AND m.createdAt > :since AND ("
            + "m.mpStatus IS NULL OR m.mpStatus IN ('created', 'action_required', 'processing') "
            + "OR (m.mpStatus IN ('processed', 'charged_back') AND m.createdAt > :recent)) ORDER BY m.updatedAt ASC")
    List<MercadoPagoOrderEntity> findOpen(@Param("since") LocalDateTime since, @Param("recent") LocalDateTime recent,
                                          Pageable pageable);
}
