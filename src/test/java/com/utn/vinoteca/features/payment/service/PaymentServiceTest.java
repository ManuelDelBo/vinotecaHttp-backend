package com.utn.vinoteca.features.payment.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.payment.entity.PaymentResolution;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.UnauthorizedException;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.mapper.OrderMapper;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.dto.PaymentRequestDTO;
import com.utn.vinoteca.features.payment.dto.PaymentResponseDTO;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.entity.TransferSettingsEntity;
import com.utn.vinoteca.features.payment.mapper.PaymentMapper;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final String USERNAME = "user@test.com";
    private static final long USER_ID = 7L;

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private PaymentMapper paymentMapper;

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private IEmailService emailService;

    @Mock
    private TransferSettingsService transferSettings;

    @Mock
    private com.utn.vinoteca.features.payment.service.PurchaseNotifier purchaseNotifier;

    @Mock
    private com.utn.vinoteca.features.payment.repository.PaymentReviewRepository reviewRepository;

    @Mock
    private com.utn.vinoteca.features.notifications.service.CustomerNotifier customerNotifier;

    @Mock
    private com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptGate mercadoPagoGate;

    @InjectMocks
    private PaymentService paymentService;

    private UserEntity user;

    @BeforeEach
    void setUp() {
        user = UserEntity.builder()
                .id(USER_ID)
                .email(USERNAME)
                .name("Ana")
                .lastName("Perez")
                .build();

        lenient().when(orderMapper.toResponseDTO(any(OrderEntity.class)))
                .thenReturn(new OrderResponseDTO());

        lenient().when(paymentMapper.toDTO(any(PaymentEntity.class)))
                .thenAnswer(invocation -> {
                    PaymentEntity payment = invocation.getArgument(0);
                    return new PaymentResponseDTO(
                            payment.getExternalId(),
                            payment.getOrder().getExternalId(),
                            payment.getPaymentMethod(),
                            payment.getAmount(),
                            payment.getPaymentStatus(),
                            payment.getCreatedAt(), null, null
                    );
                });
    }

    @Test
    void pay_whenOrderIsExpired_shouldRejectWithoutCreatingPaymentOrCancelling() {
        OrderEntity order = order(OrderStatus.PENDING_PAYMENT,
                AppTime.now().minusMinutes(1));
        PaymentRequestDTO request = requestFor(order);
        when(orderRepository.findByExternalIdForUpdate(order.getExternalId()))
                .thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.pay(request, USERNAME, false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("venció");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        verify(paymentRepository, never()).save(any(PaymentEntity.class));
    }

    @Test
    void pay_whenOrderIsAlreadyPaid_shouldRejectWithoutRestoringStock() {
        OrderEntity order = order(OrderStatus.PAID, AppTime.now().plusMinutes(10));
        PaymentRequestDTO request = requestFor(order);
        when(orderRepository.findByExternalIdForUpdate(order.getExternalId()))
                .thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.pay(request, USERNAME, false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Este pedido ya no está pendiente de pago.");

        verify(paymentRepository, never()).save(any(PaymentEntity.class));
    }

    @Test
    void pay_whenExpirationWonTheRace_shouldRejectPaymentOnCancelledOrder() {
        OrderEntity order = order(OrderStatus.CANCELLED,
                AppTime.now().minusMinutes(1));
        PaymentRequestDTO request = requestFor(order);
        when(orderRepository.findByExternalIdForUpdate(order.getExternalId()))
                .thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.pay(request, USERNAME, false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Este pedido ya no está pendiente de pago.");

        verify(paymentRepository, never()).save(any(PaymentEntity.class));
    }

    @Test
    void pay_whenOrderBelongsToAnotherUser_shouldRejectBeforePayment() {
        OrderEntity order = order(OrderStatus.PENDING_PAYMENT,
                AppTime.now().plusMinutes(10));
        order.setUser(UserEntity.builder()
                .id(99L)
                .email("other@test.com")
                .name("Other")
                .lastName("User")
                .build());
        PaymentRequestDTO request = requestFor(order);
        when(orderRepository.findByExternalIdForUpdate(order.getExternalId()))
                .thenReturn(Optional.of(order));

        assertThatThrownBy(() -> paymentService.pay(request, USERNAME, false))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("No tenés permiso para pagar este pedido.");

        verify(paymentRepository, never()).save(any(PaymentEntity.class));
    }

    @ParameterizedTest
    @EnumSource(value = PaymentMethod.class, names = {"TRANSFER"})
    void pay_neverApproves_theOrderStaysPending(PaymentMethod method) {
        OrderEntity order = pendingOrder();
        when(paymentRepository.save(any(PaymentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        // Elegir transferencia copia los datos de cobro: sin ellos el medio no esta disponible (ver el test siguiente).
        when(transferSettings.current()).thenReturn(Optional.of(transferData()));

        PaymentResponseDTO response = paymentService.pay(request(order, method), USERNAME, false);

        assertThat(response.paymentMethod()).isEqualTo(method);
        assertThat(response.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        verifyNoInteractions(emailService, purchaseNotifier, customerNotifier);
    }

    @Test
    void pay_withTransferAndNoCollectionData_isRejectedWithoutCreatingThePayment() {
        OrderEntity order = pendingOrder();
        when(transferSettings.current()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> paymentService.pay(request(order, PaymentMethod.TRANSFER), USERNAME, false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("no está disponible");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);
        verify(paymentRepository, never()).save(any(PaymentEntity.class));
    }

    private static TransferSettingsEntity transferData() {
        TransferSettingsEntity data = new TransferSettingsEntity();
        data.setHolder("Vinoteca HTTP");
        data.setBank("Banco de prueba");
        data.setCbu("0000000000000000000000");
        data.setAlias("vinoteca.prueba");
        data.setWhatsapp("5492230000000");
        return data;
    }

    @ParameterizedTest
    @EnumSource(value = PaymentMethod.class, names = {"CASH", "CREDIT_CARD", "DEBIT_CARD", "MERCADO_PAGO"})
    void pay_withASimulatedMethod_isRejectedWithoutTouchingTheOrder(PaymentMethod method) {
        OrderEntity order = order(OrderStatus.PENDING_PAYMENT, AppTime.now().plusMinutes(10));

        assertThatThrownBy(() -> paymentService.pay(request(order, method), USERNAME, false))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Ese medio de pago no está disponible.");

        verifyNoInteractions(paymentRepository, orderRepository);
    }

    @Test
    void approve_marksTheOrderPaid_andSendsOneConfirmation() {
        OrderEntity order = pendingOrder();
        PaymentEntity payment = paymentOf(order, PaymentStatus.PENDING);

        assertThat(paymentService.approve(order.getExternalId())).isEqualTo(PaymentResolution.APPLIED);
        assertThat(paymentService.approve(order.getExternalId())).isEqualTo(PaymentResolution.ALREADY_APPLIED);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
        verify(emailService).sendPurchaseConfirmationEmail(
                eq(USERNAME), eq("Ana"), any(OrderResponseDTO.class), eq(payment.getApprovedAt()));
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CANCELLED", "PENDING_PAYMENT"})
    void approve_onACancelledOrExpiredOrder_changesNothing(OrderStatus status) {
        OrderEntity order = order(status, AppTime.now().minusDays(1));
        when(orderRepository.findByExternalIdForUpdate(order.getExternalId())).thenReturn(Optional.of(order));
        PaymentEntity payment = paymentOf(order, PaymentStatus.PENDING);

        assertThat(paymentService.approve(order.getExternalId())).isEqualTo(PaymentResolution.TOO_LATE);

        assertThat(order.getStatus()).isEqualTo(status);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.PENDING);
        verifyNoInteractions(emailService);
    }

    @Test
    void reject_keepsTheOrderPending_andNeverUndoesAnApproval() {
        OrderEntity order = pendingOrder();
        PaymentEntity payment = paymentOf(order, PaymentStatus.PENDING);

        assertThat(paymentService.reject(order.getExternalId())).isEqualTo(PaymentResolution.APPLIED);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING_PAYMENT);

        payment.setPaymentStatus(PaymentStatus.APPROVED);
        order.setStatus(OrderStatus.PAID);
        assertThat(paymentService.reject(order.getExternalId())).isEqualTo(PaymentResolution.TOO_LATE);
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.APPROVED);
    }

    private OrderEntity pendingOrder() {
        OrderEntity order = order(OrderStatus.PENDING_PAYMENT, AppTime.now().plusMinutes(10));
        when(orderRepository.findByExternalIdForUpdate(order.getExternalId())).thenReturn(Optional.of(order));
        return order;
    }

    private PaymentEntity paymentOf(OrderEntity order, PaymentStatus status) {
        PaymentEntity payment = PaymentEntity.builder().order(order).paymentStatus(status).build();
        when(paymentRepository.findByOrder_ExternalId(order.getExternalId())).thenReturn(Optional.of(payment));
        return payment;
    }

    private PaymentRequestDTO request(OrderEntity order, PaymentMethod method) {
        return PaymentRequestDTO.builder().orderId(order.getExternalId()).paymentMethod(method).build();
    }

    private OrderEntity order(OrderStatus status, LocalDateTime expiresAt) {
        return OrderEntity.builder()
                .id(1L)
                .externalId(UUID.randomUUID())
                .status(status)
                .createdAt(expiresAt.minusMinutes(60))
                .expiresAt(expiresAt)
                .total(new BigDecimal("100.00"))
                .user(user)
                .build();
    }

    private PaymentRequestDTO requestFor(OrderEntity order) {
        return PaymentRequestDTO.builder()
                .orderId(order.getExternalId())
                .paymentMethod(PaymentMethod.TRANSFER)
                .build();
    }
}
