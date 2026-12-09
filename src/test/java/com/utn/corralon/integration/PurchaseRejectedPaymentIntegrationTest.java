package com.utn.corralon.integration;

import com.utn.corralon.features.payment.entity.PaymentResolution;
import com.utn.corralon.features.payment.service.IPaymentService;
import com.utn.corralon.features.order.service.IOrderLifecycleService;
import com.utn.corralon.features.order.enums.CancellationReason;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Un pago rechazado NO confirma la compra ni cancela el pedido: conserva el stock y admite reintentar. Y una
 * confirmacion que llega despues de cancelado no revive el pedido ni vuelve a mover el stock.
 */
class PurchaseRejectedPaymentIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private IPaymentService paymentService;

    @Autowired
    private IOrderLifecycleService lifecycleService;

    @Test
    void aRejectedPayment_keepsTheOrderPending_andALateApprovalChangesNothing() throws Exception {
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
        UUID id = UUID.fromString(orderId);
        pay(token, orderId, "TRANSFER");

        assertThat(paymentService.reject(id)).isEqualTo(PaymentResolution.APPLIED);
        assertThat(paymentService.reject(id)).isEqualTo(PaymentResolution.ALREADY_APPLIED);

        assertThat(statusOf(id)).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(paymentStatusOf(id)).isEqualTo(PaymentStatus.REJECTED);
        assertThat(currentStock(variant)).isEqualTo(8);

        // Se puede reintentar con otro medio, sobre el mismo pago.
        pay(token, orderId, "MERCADO_PAGO");
        assertThat(paymentStatusOf(id)).isEqualTo(PaymentStatus.PENDING);

        lifecycleService.cancelPendingOrder(id, CancellationReason.USER_CANCELLED, null);
        assertThat(paymentStatusOf(id)).isEqualTo(PaymentStatus.REJECTED);

        assertThat(paymentService.approve(id)).isEqualTo(PaymentResolution.TOO_LATE);
        assertThat(statusOf(id)).isEqualTo(OrderStatus.CANCELLED);
        assertThat(paymentStatusOf(id)).isEqualTo(PaymentStatus.REJECTED);
        assertThat(currentStock(variant)).isEqualTo(10);   // volvio una sola vez

        verify(emailService, never()).sendPurchaseConfirmationEmail(any(), any(), any(), any());
        verify(emailService, times(1)).sendOrderCancelledEmail(any(), any(), any(), any());
    }

    private void pay(String token, String orderId, String method) throws Exception {
        mockMvc.perform(post("/api/payments/pay")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orderId\": \"" + orderId + "\", \"paymentMethod\": \"" + method + "\"}"));
    }

    private OrderStatus statusOf(UUID orderId) {
        return transaction().execute(status -> orderRepository.findByExternalId(orderId).orElseThrow().getStatus());
    }

    private PaymentStatus paymentStatusOf(UUID orderId) {
        return paymentRepository.findByOrder_ExternalId(orderId).orElseThrow().getPaymentStatus();
    }
}
