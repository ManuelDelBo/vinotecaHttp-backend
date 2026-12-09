package com.utn.corralon.features.payment.mercadopago;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface MercadoPagoOrderRepository extends JpaRepository<MercadoPagoOrderEntity, Long> {

    List<MercadoPagoOrderEntity> findByPayment_IdAndStatusIn(Long paymentId, Collection<MercadoPagoOrderStatus> statuses);

    List<MercadoPagoOrderEntity> findByPayment_IdOrderById(Long paymentId);
}
