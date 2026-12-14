package com.utn.vinoteca.features.payment.mercadopago;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MercadoPagoWebhookEventRepository extends JpaRepository<MercadoPagoWebhookEventEntity, Long> {
}
