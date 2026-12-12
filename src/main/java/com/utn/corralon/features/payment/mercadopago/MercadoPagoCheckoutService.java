package com.utn.corralon.features.payment.mercadopago;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.exception.UnauthorizedException;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.orderItem.entity.OrderItemEntity;
import com.utn.corralon.features.payment.entity.PaymentEntity;
import com.utn.corralon.features.payment.entity.PaymentMethod;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.utn.corralon.features.payment.mercadopago.MercadoPagoOrderStatus.CREATING;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoOrderStatus.FAILED;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoOrderStatus.READY;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoOrderStatus.SUPERSEDED;
import static com.utn.corralon.features.payment.mercadopago.MercadoPagoOrderStatus.UNCONFIRMED;

/**
 * Unico camino para iniciar Checkout Pro. Nunca aprueba ni rechaza pagos, ni cambia el vencimiento del pedido.
 * <p>
 * Tres pasos: reservar (transaccion corta con el pedido bloqueado), crear la order SIN transaccion abierta y guardar la
 * respuesta (otra transaccion que revalida). Si no se sabe el resultado, dentro de {@link #SAFETY_MARGIN} se repite con la
 * misma clave de idempotencia; despues se pide otra: el enlace anterior nunca llego al cliente.
 */
@Slf4j
@Service
public class MercadoPagoCheckoutService {

    /** Bastante mas que los tiempos de espera del cliente HTTP. */
    static final Duration ABANDONED_AFTER = Duration.ofMinutes(1);

    /**
     * Cuanto antes que el pedido vence la order. Como una repeticion solo se hace dentro de este margen, aun creandose
     * tarde no dura mas que el pedido.
     */
    static final Duration SAFETY_MARGIN = Duration.ofMinutes(2);

    /** Minimo para que valga la pena mandar a alguien a pagar. */
    static final Duration MIN_VALIDITY = Duration.ofMinutes(3);

    private final MercadoPagoProperties properties;
    private final MercadoPagoClient client;
    private final MercadoPagoOrderRepository checkouts;
    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final TransactionTemplate transaction;
    private final EntityManager entityManager;

    public MercadoPagoCheckoutService(MercadoPagoProperties properties, MercadoPagoClient client,
                                      MercadoPagoOrderRepository checkouts, OrderRepository orders,
                                      PaymentRepository payments, PlatformTransactionManager transactionManager,
                                      EntityManager entityManager) {
        this.entityManager = entityManager;
        this.properties = properties;
        this.client = client;
        this.checkouts = checkouts;
        this.orders = orders;
        this.payments = payments;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /** O hay una order para reutilizar ({@code ready}) o hay que pedirla ({@code request}). */
    private record Reservation(MercadoPagoCheckoutDTO ready, Long checkoutId, MercadoPagoOrderRequest request) {
    }

    public MercadoPagoCheckoutDTO checkout(UUID orderId, String username) {
        String problem = properties.problem();
        if (problem != null) {
            // Solo el nombre de la variable, nunca su valor.
            log.debug("Mercado Pago sin disponibilidad: revisar {}", problem);
            throw new MercadoPagoUnavailableException(Reason.NOT_AVAILABLE);
        }

        Reservation reservation = transaction.execute(status -> reserve(orderId, username));
        if (reservation.ready() != null) {
            return reservation.ready();
        }

        MercadoPagoClient.CreatedOrder created;
        try {
            created = client.createOrder(reservation.request());
        } catch (MercadoPagoUnavailableException e) {
            transaction.executeWithoutResult(status -> {
                forgetCachedState();
                checkouts.findById(reservation.checkoutId())
                        .filter(checkout -> checkout.getStatus() == CREATING)
                        .ifPresent(checkout -> close(checkout,
                                e.getReason() == Reason.COMMUNICATION ? UNCONFIRMED : FAILED));
            });
            throw e;
        }

        MercadoPagoCheckoutDTO saved = transaction.execute(status -> save(orderId, reservation, created));
        if (saved == null) {
            throw new BusinessRuleException("El pedido cambió mientras preparábamos el pago. Actualizá la pantalla.");
        }
        return saved;
    }

    private Reservation reserve(UUID orderId, String username) {
        OrderEntity order = lock(orderId);

        if (!order.getUser().getEmail().equals(username)) {
            throw new UnauthorizedException("You are not authorized to pay this order");
        }
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessRuleException("Order is not pending payment");
        }
        LocalDateTime now = AppTime.now();
        if (order.getExpiresAt() == null || !now.isBefore(order.getExpiresAt())) {
            throw new BusinessRuleException("Order has expired");
        }

        PaymentEntity payment = mercadoPagoPayment(order, now);

        for (MercadoPagoOrderEntity checkout :
                checkouts.findByPayment_IdAndStatusIn(payment.getId(), List.of(CREATING, READY, UNCONFIRMED))) {
            boolean same = checkout.getExpiresAt().equals(order.getExpiresAt())
                    && checkout.getAmount().compareTo(order.getTotal()) == 0;

            if (checkout.getStatus() == READY && same && now.isBefore(checkout.getMpExpiresAt())) {
                return new Reservation(dto(checkout), null, null);
            }
            if (checkout.getStatus() == CREATING && now.isBefore(checkout.getUpdatedAt().plus(ABANDONED_AFTER))) {
                throw new BusinessRuleException("Estamos preparando tu pago. Probá de nuevo en unos segundos.");
            }
            if (checkout.getStatus() != READY && same && now.isBefore(checkout.getCreatedAt().plus(SAFETY_MARGIN))) {
                close(checkout, CREATING);
                return new Reservation(null, checkout.getId(), request(order, checkout));
            }
            close(checkout, SUPERSEDED);
        }
        // La base admite una sola activa: la anterior tiene que guardarse antes de insertar.
        checkouts.flush();

        Duration validity = validity(now, order.getExpiresAt());
        if (validity.compareTo(MIN_VALIDITY) < 0) {
            throw new BusinessRuleException("Queda muy poco tiempo para pagar este pedido con Mercado Pago.");
        }

        MercadoPagoOrderEntity checkout = checkouts.save(MercadoPagoOrderEntity.builder()
                .externalId(UUID.randomUUID())
                .payment(payment)
                .status(CREATING)
                .amount(order.getTotal())
                .currency("ARS")
                .externalReference(payment.getExternalId().toString())
                .expirationTime(validity.toString())
                .expiresAt(order.getExpiresAt())
                .mpExpiresAt(now.plus(validity))
                .createdAt(now)
                .updatedAt(now)
                .build());

        return new Reservation(null, checkout.getId(), request(order, checkout));
    }

    /** En minutos enteros y siempre antes que el pedido. */
    static Duration validity(LocalDateTime now, LocalDateTime deadline) {
        return Duration.between(now, deadline).minus(SAFETY_MARGIN).truncatedTo(ChronoUnit.MINUTES);
    }

    private static MercadoPagoOrderRequest request(OrderEntity order, MercadoPagoOrderEntity checkout) {
        return new MercadoPagoOrderRequest(checkout.getExternalId(), checkout.getExternalReference(),
                checkout.getAmount(), items(order), checkout.getExpirationTime());
    }

    /**
     * El pago interno del pedido, en Mercado Pago y pendiente. Solo se toma uno de otro medio si ese intento ya esta
     * cerrado (transferencia dada de baja o rechazada).
     */
    private PaymentEntity mercadoPagoPayment(OrderEntity order, LocalDateTime now) {
        PaymentEntity payment = payments.findByOrder_ExternalId(order.getExternalId())
                .orElseGet(() -> PaymentEntity.builder().order(order).createdAt(now).build());

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED) {
            throw new BusinessRuleException("Order is already paid");
        }
        if (payment.getTransferDeclaredAt() != null) {
            throw new BusinessRuleException(
                    "Ya informaste la transferencia. No cambies el medio de pago: comunicate con la vinoteca.");
        }
        if (payment.getPaymentStatus() == PaymentStatus.PENDING
                && payment.getPaymentMethod() != PaymentMethod.MERCADO_PAGO) {
            throw new BusinessRuleException(
                    "El pedido tiene otro medio de pago pendiente. Dalo de baja para pagar con Mercado Pago.");
        }

        payment.setPaymentMethod(PaymentMethod.MERCADO_PAGO);
        payment.setPaymentStatus(PaymentStatus.PENDING);
        payment.setAmount(order.getTotal());
        return payments.saveAndFlush(payment);
    }

    private MercadoPagoCheckoutDTO save(UUID orderId, Reservation reservation, MercadoPagoClient.CreatedOrder created) {
        forgetCachedState();
        OrderEntity order = lock(orderId);
        MercadoPagoOrderEntity checkout = checkouts.findById(reservation.checkoutId()).orElseThrow();
        PaymentEntity payment = checkout.getPayment();

        boolean stillValid = checkout.getStatus() == CREATING
                && order.getStatus() == OrderStatus.PENDING_PAYMENT
                && AppTime.now().isBefore(order.getExpiresAt())
                && checkout.getExpiresAt().equals(order.getExpiresAt())
                && payment.getPaymentMethod() == PaymentMethod.MERCADO_PAGO
                && payment.getPaymentStatus() == PaymentStatus.PENDING;

        // Se guarda aunque no se entregue: queda el identificador para reconocer un pago posterior.
        checkout.setMpOrderId(created.id());
        checkout.setCheckoutUrl(created.checkoutUrl());
        checkout.setMpStatus(created.status());
        close(checkout, stillValid ? READY : SUPERSEDED);

        return stillValid ? dto(checkout) : null;
    }

    /**
     * Durante una peticion web las transacciones comparten la sesion de JPA (open-in-view): sin esto se reutilizaria lo
     * leido antes de consultar a Mercado Pago y no se veria, por ejemplo, una cancelacion hecha mientras tanto.
     */
    private void forgetCachedState() {
        entityManager.clear();
    }

    private static List<MercadoPagoOrderRequest.Item> items(OrderEntity order) {
        List<MercadoPagoOrderRequest.Item> items = order.getItems().stream().map(MercadoPagoCheckoutService::item).toList();
        BigDecimal sum = items.stream().map(MercadoPagoOrderRequest.Item::amount).reduce(BigDecimal.ZERO, BigDecimal::add);

        if (sum.compareTo(order.getTotal()) != 0) {
            throw new BusinessRuleException("El importe del pedido no coincide con sus productos.");
        }
        return items;
    }

    static MercadoPagoOrderRequest.Item item(OrderItemEntity line) {
        String name = line.getProductNameSnapshot() == null ? "Producto" : line.getProductNameSnapshot();
        if (line.getVariantAttributeSnapshot() != null) {
            name += " " + line.getVariantAttributeSnapshot();
        }
        if (name.length() > 200) {
            name = name.substring(0, 200);
        }
        return new MercadoPagoOrderRequest.Item(MercadoPagoItemCode.of(line.getProductVariant().getExternalId()),
                name + " x " + line.getQuantity(), line.getSubtotal());
    }

    private OrderEntity lock(UUID orderId) {
        return orders.findByExternalIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with ID: ", orderId));
    }

    private static void close(MercadoPagoOrderEntity checkout, MercadoPagoOrderStatus status) {
        checkout.setStatus(status);
        checkout.setUpdatedAt(AppTime.now());
    }

    private static MercadoPagoCheckoutDTO dto(MercadoPagoOrderEntity checkout) {
        return new MercadoPagoCheckoutDTO(checkout.getCheckoutUrl(), checkout.getMpExpiresAt());
    }
}
