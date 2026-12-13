package com.utn.vinoteca.features.payment.mercadopago;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MercadoPagoTransactionRepository extends JpaRepository<MercadoPagoTransactionEntity, Long> {

    Optional<MercadoPagoTransactionEntity> findByMpPaymentId(String mpPaymentId);

    List<MercadoPagoTransactionEntity> findByPayment_IdOrderById(Long paymentId);

    /** Cobros marcados para que el personal decida, del mas viejo al mas nuevo. */
    List<MercadoPagoTransactionEntity> findByRequiresReviewTrueAndStatusOrderById(String status);

    /** Por pedido, el detalle del intento de cada cobro en revision. */
    @Query("SELECT t.payment.order.externalId, t.order.mpStatusDetail FROM MercadoPagoTransactionEntity t "
            + "WHERE t.requiresReview = true AND t.status = 'processed' AND t.payment.order.externalId IN :orderIds")
    List<Object[]> findUnderReview(@Param("orderIds") java.util.Collection<java.util.UUID> orderIds);
}
