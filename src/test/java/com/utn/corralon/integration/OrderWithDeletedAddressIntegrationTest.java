package com.utn.corralon.integration;

import org.springframework.data.domain.PageRequest;
import com.utn.corralon.features.address.entity.AddressEntity;
import com.utn.corralon.features.address.repository.AddressRepository;
import com.utn.corralon.features.cart.service.ICartService;
import com.utn.corralon.features.order.dto.OrderAdminResponseDTO;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.enums.CancellationReason;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.service.IOrderLifecycleService;
import com.utn.corralon.features.order.service.IOrderService;
import com.utn.corralon.features.payment.dto.PaymentRequestDTO;
import com.utn.corralon.features.payment.entity.PaymentMethod;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.service.IPaymentService;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ORD-01. Que el cliente borre una direccion no puede afectar a los pedidos
 * que ya la usaron: se tienen que poder ver, pagar, cancelar y vencer.
 */
class OrderWithDeletedAddressIntegrationTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private ICartService cartService;

    @Autowired
    private IOrderService orderService;

    @Autowired
    private IOrderLifecycleService orderLifecycleService;

    @Autowired
    private IPaymentService paymentService;

    @Autowired
    private AddressRepository addressRepository;

    @Test
    void order_canStillBeRead_withItsDeliveryAddress() {
        Scenario scenario = orderWithDeletedAddress();

        OrderAdminResponseDTO order = orderService.getAdminOrder(scenario.orderId);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        assertThat(order.getItems()).hasSize(1);
        assertThat(orderService.getAll(
                com.utn.corralon.features.order.dto.OrderListingFilter.none(), PageRequest.of(0, 100)).getContent())
                .extracting(OrderAdminResponseDTO::getExternalId)
                .contains(scenario.orderId);
    }

    @Test
    void order_canStillBePaid() {
        Scenario scenario = orderWithDeletedAddress();

        var payment = paymentService.pay(
                PaymentRequestDTO.builder().orderId(scenario.orderId).paymentMethod(PaymentMethod.TRANSFER).build(),
                scenario.buyer.getEmail(),
                false);

        assertThat(payment.status()).isEqualTo(PaymentStatus.PENDING);
        confirmPayment(scenario.orderId.toString());
        assertThat(orderService.getAdminOrder(scenario.orderId).getStatus()).isEqualTo(OrderStatus.PAID);
    }

    @Test
    void order_canStillBeCancelled_andItsStockIsReleased() {
        Scenario scenario = orderWithDeletedAddress();
        assertThat(currentStock(scenario.variant)).isEqualTo(3);

        orderLifecycleService.cancelPendingOrder(scenario.orderId, CancellationReason.USER_CANCELLED, null);

        assertThat(orderService.getAdminOrder(scenario.orderId).getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(currentStock(scenario.variant)).isEqualTo(5);
    }

    @Test
    void order_canStillExpire_andItsStockIsReleased() {
        Scenario scenario = orderWithDeletedAddress();

        boolean expired = orderLifecycleService.expireIfDue(scenario.orderId, LocalDateTime.now().plusHours(2));

        assertThat(expired).isTrue();
        assertThat(currentStock(scenario.variant)).isEqualTo(5);
    }

    private record Scenario(UserEntity buyer, ProductVariantEntity variant, UUID orderId) {
    }

    /** Pedido con envio a domicilio cuya direccion fue borrada despues por el cliente. */
    private Scenario orderWithDeletedAddress() {
        ProductVariantEntity variant = createVariant(5);
        UserEntity buyer = createBuyerWithCart(variant, 2);

        AddressEntity address = transaction().execute(status ->
                addressRepository.save(AddressEntity.builder()
                        .countryCode("AR").latitude(new java.math.BigDecimal("-38.005500"))
                        .longitude(new java.math.BigDecimal("-57.542600")).locationConfirmedAt(java.time.LocalDateTime.now())
                        .street("Av. Siempre Viva")
                        .streetNumber("742")
                        .city("Mar del Plata")
                        .zipCode("7600")
                        .active(true)
                        .user(userRepository.getReferenceById(buyer.getId()))
                        .build()));

        OrderResponseDTO order = cartService.checkout(
                buyer.getEmail(), address.getExternalId(), DeliveryType.DELIVERY,
                UUID.randomUUID().toString()).getOrder();

        // Borrado logico, igual que AddressService.delete.
        transaction().executeWithoutResult(status ->
                addressRepository.findById(address.getId()).orElseThrow().setActive(false));

        return new Scenario(buyer, variant, order.getExternalId());
    }
}
