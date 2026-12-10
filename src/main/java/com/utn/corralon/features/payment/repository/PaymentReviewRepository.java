package com.utn.corralon.features.payment.repository;

import com.utn.corralon.features.payment.entity.PaymentReviewEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentReviewRepository extends JpaRepository<PaymentReviewEntity, Long> {

    List<PaymentReviewEntity> findByPaymentIdOrderByIdDesc(Long paymentId);

    long countByPayment_IdAndDecision(Long paymentId, com.utn.corralon.features.payment.entity.ReviewDecision decision);

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT r FROM PaymentReviewEntity r JOIN FETCH r.payment p JOIN FETCH p.order o JOIN FETCH o.user "
                    + "WHERE (:decision IS NULL OR r.decision = :decision) ORDER BY r.reviewedAt DESC, r.id DESC",
            countQuery = "SELECT COUNT(r) FROM PaymentReviewEntity r WHERE (:decision IS NULL OR r.decision = :decision)")
    org.springframework.data.domain.Page<PaymentReviewEntity> findEvents(
            com.utn.corralon.features.payment.entity.ReviewDecision decision,
            org.springframework.data.domain.Pageable pageable);
}
