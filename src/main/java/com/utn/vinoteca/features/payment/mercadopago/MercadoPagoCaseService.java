package com.utn.vinoteca.features.payment.mercadopago;

import java.math.BigDecimal;
import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.orderItem.entity.OrderItemEntity;
import com.utn.vinoteca.features.payment.dto.MercadoPagoCaseDTO;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentReviewEntity;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.entity.ReviewDecision;
import com.utn.vinoteca.features.payment.repository.PaymentReviewRepository;
import com.utn.vinoteca.features.payment.service.IPaymentService;
import com.utn.vinoteca.features.payment.service.TransferMessage;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.stockMovement.service.IStockService;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Los cobros que necesitan una decision del personal. El caso esta abierto mientras el cobro siga marcado y Mercado Pago
 * lo de por aprobado: se cierra al aceptarlo como pago del pedido o al devolverlo en el panel de Mercado Pago (lo
 * confirma la consulta, no una declaracion). Aca nunca se devuelve dinero.
 */
@Service
public class MercadoPagoCaseService {

    private static final String PROCESSED = "processed";

    private final MercadoPagoTransactionRepository transactions;
    private final MercadoPagoOrderProcessor processor;
    private final MercadoPagoAdjustmentRepository adjustments;
    private final OrderRepository orders;
    private final PaymentReviewRepository reviews;
    private final UserRepository users;
    private final IPaymentService payments;
    private final IStockService stock;
    private final MercadoPagoOrderRepository checkouts;
    private final MercadoPagoAlerts alerts;
    private final CustomerNotifier customerNotifier;
    private final EntityManager entityManager;
    private final TransactionTemplate transaction;
    private final TransactionTemplate readOnly;

    public MercadoPagoCaseService(MercadoPagoTransactionRepository transactions, MercadoPagoOrderProcessor processor,
                                  MercadoPagoAdjustmentRepository adjustments, OrderRepository orders,
                                  PaymentReviewRepository reviews, UserRepository users,
                                  IPaymentService payments, IStockService stock, MercadoPagoOrderRepository checkouts,
                                  MercadoPagoAlerts alerts, CustomerNotifier customerNotifier,
                                  EntityManager entityManager,
                                  PlatformTransactionManager transactionManager) {
        this.transactions = transactions;
        this.processor = processor;
        this.adjustments = adjustments;
        this.orders = orders;
        this.reviews = reviews;
        this.users = users;
        this.payments = payments;
        this.stock = stock;
        this.checkouts = checkouts;
        this.alerts = alerts;
        this.customerNotifier = customerNotifier;
        this.entityManager = entityManager;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    public List<MercadoPagoCaseDTO> open() {
        return readOnly.execute(status -> transactions.findByRequiresReviewTrueAndStatusOrderById(PROCESSED).stream()
                .map(this::toDTO)
                .toList());
    }

    /** Consulta a Mercado Pago y registra lo que informe: una devolucion cierra el caso. */
    public void verify(String mpPaymentId) {
        String mpOrderId = openCase(mpPaymentId);
        processor.process(mpOrderId);
        entityManager.clear();
    }

    /**
     * Vuelve a consultar los pagos de Mercado Pago de un pedido. Aplica solo lo que Mercado Pago confirme, por el mismo
     * camino que un aviso.
     */
    public void verifyOrder(UUID orderId) {
        List<String> known = readOnly.execute(status -> checkouts.findKnownByOrder(orderId).stream()
                .map(MercadoPagoOrderEntity::getMpOrderId)
                .toList());
        if (known.isEmpty()) {
            throw new BusinessRuleException("Este pedido no tiene pagos de Mercado Pago para verificar.");
        }
        entityManager.clear();
        boolean failed = false;
        for (String mpOrderId : known) {
            try {
                processor.process(mpOrderId);
            } catch (MercadoPagoUnavailableException e) {
                failed = true;
            }
        }
        entityManager.clear();
        if (failed) {
            throw new BusinessRuleException("No pudimos consultar todos los pagos en Mercado Pago. Lo que no se "
                    + "confirmó quedó como estaba: probá de nuevo en unos minutos.");
        }
    }

    /** Acepta el cobro como pago del pedido. Si estaba cancelado, primero vuelve a reservar el stock. */
    public void accept(String mpPaymentId, String reviewerEmail) {
        String mpOrderId = openCase(mpPaymentId);
        Optional<String> problem = processor.chargeProblem(mpOrderId, mpPaymentId);
        entityManager.clear();
        if (problem.isPresent()) {
            throw new BusinessRuleException(problem.get());
        }

        UUID orderId = readOnly.execute(status -> find(mpPaymentId).getPayment().getOrder().getExternalId());
        entityManager.clear();

        transaction.executeWithoutResult(status -> {
            OrderEntity order = orders.findByExternalIdForUpdate(orderId).orElseThrow();
            MercadoPagoTransactionEntity charge = find(mpPaymentId);

            if (!charge.isRequiresReview() || !PROCESSED.equals(charge.getStatus())) {
                // La consulta de recien pudo aplicarlo sola, o alguien lo resolvio a la vez.
                if (order.getStatus() == OrderStatus.PAID && !charge.isRequiresReview()) {
                    return;
                }
                throw new BusinessRuleException("Este cobro ya se resolvió. Actualizá la pantalla.");
            }
            Returned returned = returned(charge);
            if (!acceptable(order, charge, returned)) {
                throw new BusinessRuleException(resolution(charge, returned));
            }

            UserEntity reviewer = users.findByEmail(reviewerEmail)
                    .orElseThrow(() -> new BusinessRuleException("No se pudo identificar quién revisa."));
            boolean cancelled = order.getStatus() == OrderStatus.CANCELLED;
            if (cancelled) {
                reserveAgain(order, reviewer);
            }

            charge.setRequiresReview(false);
            charge.setUpdatedAt(AppTime.now());
            payments.acceptReviewedCharge(orderId);
            alerts.resolveCharge(order, mpPaymentId);
            if (cancelled) {
                customerNotifier.orderReactivated(order);
            }

            reviews.save(PaymentReviewEntity.builder()
                    .payment(charge.getPayment())
                    .decision(ReviewDecision.CONFIRMED)
                    .reason("Cobro de Mercado Pago " + mpPaymentId + " aceptado"
                            + (cancelled ? ": el pedido cancelado se reactivó" : ""))
                    .reviewerUserId(reviewer.getId())
                    .reviewerName(name(reviewer))
                    .reviewedAt(AppTime.now())
                    .build());
        });
    }

    private String openCase(String mpPaymentId) {
        String mpOrderId = readOnly.execute(status -> {
            MercadoPagoTransactionEntity charge = find(mpPaymentId);
            if (!charge.isRequiresReview() || !PROCESSED.equals(charge.getStatus())) {
                throw new BusinessRuleException("Este cobro ya se resolvió. Actualizá la pantalla.");
            }
            return charge.getOrder().getMpOrderId();
        });
        // La consulta siguiente tiene que ver la base y no lo que quedo en la sesion de la peticion.
        entityManager.clear();
        return mpOrderId;
    }

    /** Todo o nada: si falta una unidad no se reserva nada y el pedido sigue cancelado, en revision. */
    private void reserveAgain(OrderEntity order, UserEntity reviewer) {
        stock.lockVariantsForUpdate(order.getItems().stream()
                .map(item -> item.getProductVariant().getExternalId())
                .toList());

        List<String> missing = stockOf(order).stream()
                .filter(item -> item.available() < item.required())
                .map(item -> item.product() + " (hay " + item.available() + ", hacen falta " + item.required() + ")")
                .toList();
        if (!missing.isEmpty()) {
            throw new BusinessRuleException("No hay stock suficiente para reactivar el pedido: "
                    + String.join("; ", missing) + ". El caso sigue en revisión.");
        }

        for (OrderItemEntity item : order.getItems()) {
            stock.registerSale(item.getProductVariant().getExternalId(), item.getQuantity(), order.getId(),
                    item.getId(), reviewer.getId(), "Pedido reactivado por un cobro de Mercado Pago aceptado");
        }
    }

    /** Lo que pide el pedido de cada presentacion y lo que hay. Una presentacion dada de baja cuenta como sin stock. */
    private List<MercadoPagoCaseDTO.Item> stockOf(OrderEntity order) {
        Map<Long, Integer> required = new LinkedHashMap<>();
        Map<Long, ProductVariantEntity> variants = new LinkedHashMap<>();
        Map<Long, String> names = new LinkedHashMap<>();
        for (OrderItemEntity item : order.getItems()) {
            ProductVariantEntity variant = item.getProductVariant();
            required.merge(variant.getId(), item.getQuantity(), Integer::sum);
            variants.put(variant.getId(), variant);
            String name = item.getProductNameSnapshot() != null
                    ? item.getProductNameSnapshot() : variant.getProduct().getName();
            names.putIfAbsent(variant.getId(), name);
        }
        List<MercadoPagoCaseDTO.Item> result = new ArrayList<>();
        required.forEach((id, quantity) -> {
            ProductVariantEntity variant = variants.get(id);
            result.add(new MercadoPagoCaseDTO.Item(names.get(id), quantity,
                    Boolean.TRUE.equals(variant.getActive()) ? variant.getStock() : 0));
        });
        return result;
    }

    /** Lo devuelto o disputado de un cobro, segun lo ultimo que informo Mercado Pago. */
    private record Returned(boolean chargeback, boolean refund, boolean inProgress, BigDecimal refunded) {
        boolean any() {
            return chargeback || refund;
        }
    }

    private Returned returned(MercadoPagoTransactionEntity charge) {
        List<MercadoPagoAdjustmentEntity> own = adjustments.findByPayment_IdOrderById(charge.getPayment().getId())
                .stream()
                .filter(a -> a.getMpPaymentId() == null || a.getMpPaymentId().equals(charge.getMpPaymentId()))
                .filter(a -> MercadoPagoReturns.counts(a.getStatus()))
                .toList();
        boolean chargeback = own.stream().anyMatch(a -> a.getKind() == MercadoPagoAdjustmentEntity.Kind.CHARGEBACK);
        boolean refund = own.stream().anyMatch(a -> a.getKind() == MercadoPagoAdjustmentEntity.Kind.REFUND)
                || MercadoPagoReturns.partiallyRefunded(charge.getStatusDetail())
                || MercadoPagoReturns.partiallyRefunded(charge.getOrder().getMpStatusDetail());
        boolean inProgress = own.stream().anyMatch(a -> MercadoPagoReturns.IN_PROGRESS.contains(a.getStatus()));
        BigDecimal refunded = own.stream()
                .filter(a -> a.getKind() == MercadoPagoAdjustmentEntity.Kind.REFUND && a.getAmount() != null
                        && (a.getStatus() == null || !MercadoPagoReturns.IN_PROGRESS.contains(a.getStatus())))
                .map(MercadoPagoAdjustmentEntity::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Returned(chargeback, refund, inProgress, refunded);
    }

    private static boolean acceptable(OrderEntity order, MercadoPagoTransactionEntity charge, Returned returned) {
        return order.getStatus() != OrderStatus.PAID
                && !returned.any()
                && mismatch(charge).isEmpty()
                && charge.getPayment().getPaymentStatus() != PaymentStatus.APPROVED
                && charge.getPaidAmount() != null && charge.getPaidAmount().compareTo(order.getTotal()) == 0;
    }

    private MercadoPagoCaseDTO toDTO(MercadoPagoTransactionEntity charge) {
        PaymentEntity payment = charge.getPayment();
        OrderEntity order = payment.getOrder();
        boolean cancelled = order.getStatus() == OrderStatus.CANCELLED;
        List<MercadoPagoCaseDTO.Item> items = cancelled ? stockOf(order) : List.of();
        Returned returned = returned(charge);
        boolean canAccept = acceptable(order, charge, returned);

        return new MercadoPagoCaseDTO(charge.getMpPaymentId(), order.getExternalId(),
                TransferMessage.orderNumber(order.getExternalId()), name(order.getUser()), order.getUser().getEmail(),
                charge.getPaidAmount() != null ? charge.getPaidAmount() : charge.getAmount(), order.getTotal(),
                charge.getCreatedAt(), order.getStatus(), reason(order, payment, charge, returned),
                canAccept ? null : resolution(charge, returned), canAccept,
                items.stream().allMatch(item -> item.available() >= item.required()), items,
                currency(charge), charge.getStatus(), charge.getStatusDetail(), returned.refunded());
    }

    /** La del intento, salvo que Mercado Pago haya informado otra. */
    private static String currency(MercadoPagoTransactionEntity charge) {
        String detail = charge.getOrder().getMpStatusDetail();
        return "moneda".equals(MercadoPagoMismatch.of(detail))
                ? MercadoPagoMismatch.informed(detail) : charge.getOrder().getCurrency();
    }

    /** Lo que no coincidio en la ultima consulta (ver {@link MercadoPagoMismatch}); vacio si coincidio. */
    private static String mismatch(MercadoPagoTransactionEntity charge) {
        return MercadoPagoMismatch.of(charge.getOrder().getMpStatusDetail());
    }

    private static String reason(OrderEntity order, PaymentEntity payment, MercadoPagoTransactionEntity charge,
                                 Returned returned) {
        switch (mismatch(charge)) {
            case "referencia":
                return "La referencia que informa Mercado Pago no es la de este pedido.";
            case "cuenta":
                return "El cobro figura en una cuenta de Mercado Pago que no es la de la tienda.";
            case "aplicacion":
                return "El cobro se hizo desde una aplicación de Mercado Pago que no es la de la tienda.";
            case "moneda":
                return "La moneda del cobro no es la del pedido.";
            default:
        }
        if (returned.chargeback()) {
            return "El cobro tiene un contracargo.";
        }
        if (returned.refund()) {
            return "El cobro tiene una devolución que no cubre todo el importe.";
        }
        if (order.getStatus() == OrderStatus.PAID) {
            return "Cobro de más: el pedido ya estaba pagado.";
        }
        if (!mismatch(charge).isEmpty() || charge.getPaidAmount() == null
                || charge.getPaidAmount().compareTo(order.getTotal()) != 0) {
            return "El importe cobrado no coincide con el del pedido.";
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return "Cobro recibido con el pedido cancelado.";
        }
        if (payment.getPaymentMethod() != PaymentMethod.MERCADO_PAGO) {
            return "El pedido tiene otro medio de pago elegido.";
        }
        return "Los datos del cobro no coinciden con el pedido: revisalo en Mercado Pago.";
    }

    /** Como se resuelve un cobro que no se puede aceptar. La aplicacion nunca devuelve dinero. */
    private static String resolution(MercadoPagoTransactionEntity charge, Returned returned) {
        if (MercadoPagoMismatch.isUnverified(charge.getOrder().getMpStatusDetail())) {
            return "No se puede aceptar porque no está validado. Revisalo en el panel de Mercado Pago y, si corresponde, "
                    + "devolvelo desde ahí. Después tocá Verificar.";
        }
        if (returned.chargeback()) {
            return "No se puede aceptar. El contracargo se resuelve en Mercado Pago; después tocá Verificar.";
        }
        if (returned.inProgress()) {
            return "No se puede aceptar: hay una devolución en proceso en Mercado Pago. Tocá Verificar cuando termine.";
        }
        if (returned.refund()) {
            BigDecimal charged = charge.getPaidAmount() != null ? charge.getPaidAmount() : charge.getAmount();
            BigDecimal remaining = charged.subtract(returned.refunded());
            boolean known = returned.refunded().signum() > 0 && remaining.signum() > 0;
            return "No se puede aceptar: ya se devolvió una parte"
                    + (known ? " ($" + returned.refunded() + " de $" + charged + ")" : "") + ". Devolvé el resto"
                    + (known ? " ($" + remaining + ")" : "") + " desde Mercado Pago y después tocá Verificar.";
        }
        return "No se puede aceptar. Devolvelo desde Mercado Pago y después tocá Verificar.";
    }

    private MercadoPagoTransactionEntity find(String mpPaymentId) {
        return transactions.findByMpPaymentId(mpPaymentId)
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos el cobro: ", mpPaymentId));
    }

    private static String name(UserEntity user) {
        return (user.getName() + " " + user.getLastName()).trim();
    }
}
