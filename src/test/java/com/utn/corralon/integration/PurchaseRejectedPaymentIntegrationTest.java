package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Un pago rechazado NO confirma la compra: no sale el correo de compra confirmada; el pedido se cancela y
 * el cliente recibe el aviso de cancelacion. El rechazo se fuerza con la propiedad de pruebas controladas
 * de la simulacion de pagos (por eso esta clase tiene su propio contexto).
 */
@TestPropertySource(properties = "app.payments.simulation.force-rejection=true")
class PurchaseRejectedPaymentIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Test
    void aRejectedPayment_neverSendsAPurchaseConfirmation() throws Exception {
        String token = registerCustomer();
        ProductVariantEntity variant = createVariant(10);
        mockMvc.perform(post("/api/carts/items")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"productVariantId\": \"" + variant.getExternalId() + "\", \"quantity\": 2}"));
        String orderId = JsonPath.read(mockMvc.perform(post("/api/carts/checkout")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .param("deliveryType", "PICKUP"))
                .andReturn().getResponse().getContentAsString(), "$.externalId");

        mockMvc.perform(post("/api/payments/pay")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + orderId + "\", \"paymentMethod\": \"CREDIT_CARD\"}"));

        OrderEntity order = transaction().execute(status ->
                orderRepository.findByExternalId(UUID.fromString(orderId)).orElseThrow());
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(paymentRepository.findByOrder_ExternalId(UUID.fromString(orderId)).orElseThrow().getPaymentStatus())
                .isEqualTo(PaymentStatus.REJECTED);
        assertThat(currentStock(variant)).isEqualTo(10);   // el stock reservado volvio

        verify(emailService, never()).sendPurchaseConfirmationEmail(any(), any(), any(), any());
        verify(emailService, never()).sendOrderStatusChangedEmail(any(), any(), any(), eq("PAID"));
        verify(emailService, times(1)).sendOrderCancelledEmail(any(), any(), any(), any());
    }
}
