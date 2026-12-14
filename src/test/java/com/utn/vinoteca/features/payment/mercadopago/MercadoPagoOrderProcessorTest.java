package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentResolution;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoClient.RemoteOrder;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoClient.RemotePayment;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import com.utn.vinoteca.features.payment.service.IPaymentService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTestProperties.of;
import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTestProperties.production;
import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoTestProperties.test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Que aprueba y que no el unico camino de aprobacion, sin base de datos. */
class MercadoPagoOrderProcessorTest {

    private static final BigDecimal TOTAL = new BigDecimal("100.00");
    private static final Instant UPDATED = Instant.parse("2026-12-10T10:00:00Z");

    private final MercadoPagoClient client = mock(MercadoPagoClient.class);
    private final MercadoPagoOrderRepository checkouts = mock(MercadoPagoOrderRepository.class);
    private final MercadoPagoTransactionRepository transactions = mock(MercadoPagoTransactionRepository.class);
    private final MercadoPagoAdjustmentRepository adjustments = mock(MercadoPagoAdjustmentRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final IPaymentService payments = mock(IPaymentService.class);
    private final MercadoPagoAlerts alerts = mock(MercadoPagoAlerts.class);

    private final OrderEntity order = mock(OrderEntity.class);
    private final PaymentEntity payment = mock(PaymentEntity.class);
    private final List<MercadoPagoTransactionEntity> stored = new ArrayList<>();
    private MercadoPagoOrderEntity local;
    private PaymentStatus paymentStatus = PaymentStatus.PENDING;

    @BeforeEach
    void setUp() {
        UUID orderId = UUID.randomUUID();
        when(order.getExternalId()).thenReturn(orderId);
        when(order.getTotal()).thenReturn(TOTAL);
        when(order.getStatus()).thenReturn(OrderStatus.PENDING_PAYMENT);
        when(order.getExpiresAt()).thenReturn(AppTime.now().plusHours(1));
        when(payment.getId()).thenReturn(1L);
        when(payment.getOrder()).thenReturn(order);
        when(payment.getPaymentMethod()).thenReturn(PaymentMethod.MERCADO_PAGO);
        when(payment.getPaymentStatus()).thenAnswer(call -> paymentStatus);

        local = MercadoPagoOrderEntity.builder().payment(payment).status(MercadoPagoOrderStatus.READY).amount(TOTAL)
                .externalReference("referencia").mpOrderId("ORD1").createdAt(AppTime.now()).build();

        when(checkouts.findByMpOrderId("ORD1")).thenReturn(Optional.of(local));
        when(checkouts.findById(any())).thenReturn(Optional.of(local));
        when(orders.findByExternalIdForUpdate(orderId)).thenReturn(Optional.of(order));
        when(transactions.findByMpPaymentId(anyString())).thenAnswer(call -> stored.stream()
                .filter(t -> t.getMpPaymentId().equals(call.getArgument(0))).findFirst());
        when(transactions.save(any())).thenAnswer(call -> {
            MercadoPagoTransactionEntity saved = call.getArgument(0);
            if (!stored.contains(saved)) {
                stored.add(saved);
            }
            return saved;
        });
        when(transactions.findByPayment_IdOrderById(1L)).thenAnswer(call -> stored);
        when(payments.approveMercadoPago(orderId)).thenAnswer(call -> {
            paymentStatus = PaymentStatus.APPROVED;
            return PaymentResolution.APPLIED;
        });
    }

    private MercadoPagoOrderProcessor processor(MercadoPagoProperties properties) {
        return new MercadoPagoOrderProcessor(properties, client, checkouts, transactions, adjustments, orders,
                payments, alerts, mock(com.utn.vinoteca.features.notifications.service.CustomerNotifier.class),
                mock(EntityManager.class), mock(PlatformTransactionManager.class));
    }

    private MercadoPagoOrderProcessor sandbox() {
        return processor(of("test", test(), production()));
    }

    private static RemoteOrder remote(String reference, String total, String paid, String currency, String user,
                                      Instant updated, String application) {
        return new RemoteOrder("ORD1", "processed", "accredited", reference,
                total == null ? null : new BigDecimal(total), null, currency, user, updated,
                List.of(new RemotePayment("PAY1", "processed", "accredited", TOTAL,
                        paid == null ? null : new BigDecimal(paid))),
                List.of(), List.of(), application);
    }

    private static RemoteOrder good() {
        return remote("referencia", "100.00", "100.00", "ARS", "123456", UPDATED, null);
    }

    private MercadoPagoVerdict process(RemoteOrder answer) {
        when(client.getOrder("ORD1")).thenReturn(answer);
        return sandbox().process("ORD1");
    }

    @Test
    void aMatchingPayment_isApprovedThroughThePaymentService() {
        assertThat(process(good())).isEqualTo(MercadoPagoVerdict.PAID);
        verify(payments).approveMercadoPago(order.getExternalId());
    }

    @Test
    void aMismatchedChargeOnAnOrderPaidByTransfer_isStillListedForReview() {
        paymentStatus = PaymentStatus.APPROVED;
        when(payment.getPaymentMethod()).thenReturn(PaymentMethod.TRANSFER);
        when(order.getStatus()).thenReturn(OrderStatus.PAID);

        process(remote("referencia", "100.00", "100.00", "ARS", "999999", UPDATED, null));

        assertThat(stored).singleElement().matches(MercadoPagoTransactionEntity::isRequiresReview);
    }

    @Test
    void anythingMissingOrDifferent_neverApproves() {
        for (RemoteOrder wrong : new RemoteOrder[]{
                remote("otra", "100.00", "100.00", "ARS", "123456", UPDATED, null),
                remote("referencia", "1.00", "100.00", "ARS", "123456", UPDATED, null),
                remote("referencia", null, "100.00", "ARS", "123456", UPDATED, null),
                remote("referencia", "100.00", "99.99", "ARS", "123456", UPDATED, null),
                remote("referencia", "100.00", null, "ARS", "123456", UPDATED, null),
                remote("referencia", "100.00", "100.00", "USD", "123456", UPDATED, null),
                remote("referencia", "100.00", "100.00", null, "123456", UPDATED, null),
                remote("referencia", "100.00", "100.00", "ARS", "999999", UPDATED, null),
                remote("referencia", "100.00", "100.00", "ARS", null, UPDATED, null)}) {
            assertThat(process(wrong)).isEqualTo(MercadoPagoVerdict.REVIEW);
        }
        verify(payments, never()).approveMercadoPago(any());
    }

    @Test
    void theCollectorIsTheOneOfTheActiveEnvironment() {
        when(client.getOrder("ORD1")).thenReturn(good());

        assertThat(processor(of("production", test(), production())).process("ORD1"))
                .isEqualTo(MercadoPagoVerdict.REVIEW);
        verify(payments, never()).approveMercadoPago(any());
    }

    @Test
    void anotherApplication_isRejectedWhenOneIsConfigured() {
        when(client.getOrder("ORD1"))
                .thenReturn(remote("referencia", "100.00", "100.00", "ARS", "123456", UPDATED, "77"));
        MercadoPagoProperties properties = of("test",
                MercadoPagoTestProperties.credentials("t", "s", "123456", "88"), production());

        assertThat(processor(properties).process("ORD1")).isEqualTo(MercadoPagoVerdict.REVIEW);
        verify(payments, never()).approveMercadoPago(any());
    }

    @Test
    void aRepeatedEvent_approvesOnlyOnce() {
        assertThat(process(good())).isEqualTo(MercadoPagoVerdict.PAID);
        assertThat(process(good())).isEqualTo(MercadoPagoVerdict.PAID);

        verify(payments, times(1)).approveMercadoPago(any());
    }

    @Test
    void anOlderOrUndatedAnswer_doesNotMoveTheStateBack() {
        process(good());

        assertThat(process(remote("referencia", "100.00", "100.00", "ARS", "123456", UPDATED.minusSeconds(60), null)))
                .isEqualTo(MercadoPagoVerdict.STALE);
        assertThat(process(remote("referencia", "100.00", "100.00", "ARS", "123456", null, null)))
                .isEqualTo(MercadoPagoVerdict.STALE);
    }

    @Test
    void aLatePayment_isNotAppliedAndIsFlaggedForReview() {
        UUID orderId = order.getExternalId();
        doReturn(PaymentResolution.TOO_LATE).when(payments).approveMercadoPago(orderId);

        assertThat(process(good())).isEqualTo(MercadoPagoVerdict.PAID_NOT_APPLIED);
        assertThat(stored).allMatch(MercadoPagoTransactionEntity::isRequiresReview);
    }

    @Test
    void aFailedQuery_changesNothing_andTheReconciliationAppliesItLater() {
        MercadoPagoProperties properties = of("test", test(), production());
        when(checkouts.findDue(any(), any(), any(), any(), any(), any(), any(), any())).thenReturn(List.of(local));
        when(client.getOrder("ORD1"))
                .thenThrow(new MercadoPagoUnavailableException(Reason.COMMUNICATION))
                .thenReturn(good());
        MercadoPagoReconciliationScheduler reconciliation =
                new MercadoPagoReconciliationScheduler(properties, checkouts, processor(properties));

        assertThat(reconciliation.run()).isZero();
        verify(payments, never()).approveMercadoPago(any());

        assertThat(reconciliation.run()).isEqualTo(1);
        verify(payments).approveMercadoPago(order.getExternalId());
    }

    @Test
    void anUnverifiedAccount_changesNothing() {
        when(client.getOrder("ORD1")).thenThrow(new MercadoPagoUnavailableException(Reason.NOT_AVAILABLE));

        assertThatThrownBy(() -> sandbox().process("ORD1")).isInstanceOf(MercadoPagoUnavailableException.class);
        verify(payments, never()).approveMercadoPago(any());
    }
}
