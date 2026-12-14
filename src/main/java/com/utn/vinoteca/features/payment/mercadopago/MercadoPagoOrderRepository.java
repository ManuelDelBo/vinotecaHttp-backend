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
     * Orders que todavia pueden cambiar y a las que ya les toca una consulta: cuanto mas viejas, mas espaciadas. Sin
     * estado final (o con uno desconocido) se siguen hasta {@code giveUp}; las cobradas o con contracargo, hasta
     * {@code money} (un reembolso posterior llega ademas por aviso). Las mas desactualizadas primero.
     */
    @Query("SELECT m FROM MercadoPagoOrderEntity m WHERE m.mpOrderId IS NOT NULL AND ("
            + "((m.mpStatus IS NULL OR m.mpStatus NOT IN "
            + "('failed', 'canceled', 'expired', 'refunded', 'processed', 'charged_back')) "
            + "AND m.createdAt > :giveUp AND (m.createdAt > :hour "
            + "OR (m.createdAt > :day AND m.updatedAt <= :quarterAgo) "
            + "OR (m.createdAt > :week AND m.updatedAt <= :hour) OR m.updatedAt <= :sixHoursAgo)) "
            + "OR (m.mpStatus IN ('processed', 'charged_back') AND m.createdAt > :money AND (m.createdAt > :hour "
            + "OR (m.createdAt > :week AND m.updatedAt <= :hour) OR m.updatedAt <= :day))) "
            + "ORDER BY m.updatedAt ASC")
    List<MercadoPagoOrderEntity> findDue(@Param("quarterAgo") LocalDateTime quarterAgo,
                                         @Param("hour") LocalDateTime hourAgo,
                                         @Param("sixHoursAgo") LocalDateTime sixHoursAgo,
                                         @Param("day") LocalDateTime dayAgo, @Param("week") LocalDateTime weekAgo,
                                         @Param("money") LocalDateTime moneySince,
                                         @Param("giveUp") LocalDateTime giveUp, Pageable pageable);

    /** Sin estado final pasado el plazo de seguimiento: ya no se consultan solas. */
    @Query("SELECT m FROM MercadoPagoOrderEntity m WHERE m.mpOrderId IS NOT NULL AND m.createdAt <= :giveUp AND "
            + "(m.mpStatus IS NULL OR m.mpStatus NOT IN "
            + "('failed', 'canceled', 'expired', 'refunded', 'processed', 'charged_back')) ORDER BY m.createdAt DESC")
    List<MercadoPagoOrderEntity> findGivenUp(@Param("giveUp") LocalDateTime giveUp, Pageable pageable);
}
