package com.utn.corralon.features.payment.repository;

import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.payment.entity.PaymentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;


@Repository
public interface PaymentRepository extends JpaRepository<PaymentEntity, Long> {
    @Query("SELECT p FROM PaymentEntity p JOIN FETCH p.order WHERE p.externalId = :id")
    Optional<PaymentEntity> findByExternalIdWithOrder(UUID id);

    Optional<PaymentEntity> findByOrder_ExternalId(UUID orderExternalId);

    /** Transferencias sin resolver: primero las avisadas por el cliente, de la mas antigua a la mas nueva. */
    @Query(value = "SELECT p FROM PaymentEntity p JOIN FETCH p.order o JOIN FETCH o.user "
            + "WHERE p.paymentMethod = 'TRANSFER' AND p.paymentStatus = 'PENDING' AND o.status = 'PENDING_PAYMENT' "
            + "ORDER BY CASE WHEN p.transferDeclaredAt IS NULL THEN 1 ELSE 0 END, p.transferDeclaredAt, p.id",
            countQuery = "SELECT COUNT(p) FROM PaymentEntity p WHERE p.paymentMethod = 'TRANSFER' "
                    + "AND p.paymentStatus = 'PENDING' AND p.order.status = 'PENDING_PAYMENT'")
    Page<PaymentEntity> findPendingTransfers(Pageable pageable);

    /** Solo las avisadas: las que muestra la campanita. */
    @Query("SELECT p FROM PaymentEntity p JOIN FETCH p.order o JOIN FETCH o.user "
            + "WHERE p.paymentMethod = 'TRANSFER' AND p.paymentStatus = 'PENDING' AND o.status = 'PENDING_PAYMENT' "
            + "AND p.transferDeclaredAt IS NOT NULL ORDER BY p.transferDeclaredAt, p.id")
    List<PaymentEntity> findDeclaredTransfers(Pageable pageable);

    @Query("SELECT COUNT(p) FROM PaymentEntity p WHERE p.paymentMethod = 'TRANSFER' AND p.paymentStatus = 'PENDING' "
            + "AND p.order.status = 'PENDING_PAYMENT' AND p.transferDeclaredAt IS NOT NULL")
    long countDeclaredTransfers();

    /**
     * Historial de operaciones resueltas. {@code state}: APPROVED, REJECTED (rechazado, el pedido sigue), CANCELLED
     * (pedido cancelado o transferencia dada de baja), EXPIRED o null para todas.
     */
    @Query(value = "SELECT p FROM PaymentEntity p JOIN FETCH p.order o JOIN FETCH o.user WHERE " + HISTORY_FILTER
            + " ORDER BY p.id DESC",
            countQuery = "SELECT COUNT(p) FROM PaymentEntity p JOIN p.order o WHERE " + HISTORY_FILTER)
    Page<PaymentEntity> findHistory(String state, Pageable pageable);

    String HISTORY_FILTER = "(p.paymentStatus <> 'PENDING' OR o.status = 'CANCELLED') AND (:state IS NULL "
            + "OR (:state = 'APPROVED' AND p.paymentStatus = 'APPROVED') "
            + "OR (:state = 'EXPIRED' AND p.paymentStatus <> 'APPROVED' AND o.status = 'CANCELLED' "
            + "    AND o.cancellationReason = 'EXPIRED') "
            + "OR (:state = 'CANCELLED' AND p.paymentStatus <> 'APPROVED' AND "
            + "    ((o.status = 'CANCELLED' AND COALESCE(o.cancellationReason, '') <> 'EXPIRED') "
            + "     OR (o.status <> 'CANCELLED' AND p.transferCancelledAt IS NOT NULL))) "
            + "OR (:state = 'REJECTED' AND p.paymentStatus = 'REJECTED' AND o.status <> 'CANCELLED' "
            + "    AND p.transferCancelledAt IS NULL))";

    /** Pagos todavia sin resolver de pedidos del usuario. */
    boolean existsByOrder_UserAndPaymentStatus(UserEntity user, PaymentStatus paymentStatus);
}
