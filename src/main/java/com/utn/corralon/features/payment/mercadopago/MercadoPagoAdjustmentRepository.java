package com.utn.corralon.features.payment.mercadopago;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MercadoPagoAdjustmentRepository extends JpaRepository<MercadoPagoAdjustmentEntity, Long> {

    Optional<MercadoPagoAdjustmentEntity> findByKindAndMpAdjustmentId(MercadoPagoAdjustmentEntity.Kind kind,
                                                                      String mpAdjustmentId);

    List<MercadoPagoAdjustmentEntity> findByPayment_IdOrderById(Long paymentId);
}
