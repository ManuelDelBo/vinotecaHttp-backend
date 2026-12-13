package com.utn.vinoteca.features.payment.mercadopago;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MercadoPagoTransactionRepository extends JpaRepository<MercadoPagoTransactionEntity, Long> {

    Optional<MercadoPagoTransactionEntity> findByMpPaymentId(String mpPaymentId);

    List<MercadoPagoTransactionEntity> findByPayment_IdOrderById(Long paymentId);
}
