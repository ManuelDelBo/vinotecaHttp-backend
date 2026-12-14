package com.utn.vinoteca.features.payment.mercadopago;

import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentResolution;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoClient.RemoteAdjustment;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoClient.RemoteOrder;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoClient.RemotePayment;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoUnavailableException.Reason;
import com.utn.vinoteca.features.payment.service.IPaymentService;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderStatus.CREATING;
import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderStatus.READY;
import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderStatus.SUPERSEDED;
import static com.utn.vinoteca.features.payment.mercadopago.MercadoPagoOrderStatus.UNCONFIRMED;

/**
 * Unico lugar donde un pago de Mercado Pago se aprueba o se rechaza. Nunca se confia en lo que dice un aviso: se
 * consulta la order a Mercado Pago (fuera de toda transaccion) y solo esa respuesta decide, despues de comprobar que es
 * de nuestro pedido: referencia, importe, moneda y cuenta que cobra.
 * <p>
 * Es idempotente y seguro ante concurrencia: la aplicacion se hace con el pedido bloqueado (el mismo bloqueo que usan el
 * pago, la cancelacion y el vencimiento) y una respuesta mas vieja que la ya guardada se ignora.
 */
@Slf4j
@Service
public class MercadoPagoOrderProcessor {

    private static final Set<String> ENDED = Set.of("failed", "canceled", "expired", "refunded");

    /** Desde cuando se avisa que una order sin estado final no se puede verificar. */
    static final Duration UNVERIFIABLE_AFTER = Duration.ofHours(2);

    /** Cuanto despues de vencido se avisa que un pedido se sigue reteniendo. */
    static final Duration RETAINED_AFTER = Duration.ofHours(24);

    /** Las alertas sin pedido no tienen en la base nada que impida repetirlas. */
    private final Object unassociatedAlerts = new Object();

    /** Identificadores de Mercado Pago: se validan antes de usarlos en una URL. */
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** Cuanto puede estar "processing" antes de avisar al personal. */
    static final Duration LONG_PROCESSING = Duration.ofHours(48);

    /** Estados finales de un intento de pago: cualquier otro (o desconocido) se considera en curso. */
    private static final Set<String> FINAL_PAYMENT = Set.of(
            "processed", "failed", "canceled", "expired", "refunded", "charged_back", "rejected");

    private final MercadoPagoProperties properties;
    private final MercadoPagoClient client;
    private final MercadoPagoOrderRepository checkouts;
    private final MercadoPagoTransactionRepository transactions;
    private final MercadoPagoAdjustmentRepository adjustments;
    private final OrderRepository orders;
    private final IPaymentService paymentService;
    private final MercadoPagoAlerts alerts;
    private final CustomerNotifier customerNotifier;
    private final EntityManager entityManager;
    private final TransactionTemplate transaction;

    public MercadoPagoOrderProcessor(MercadoPagoProperties properties, MercadoPagoClient client,
                                     MercadoPagoOrderRepository checkouts, MercadoPagoTransactionRepository transactions,
                                     MercadoPagoAdjustmentRepository adjustments, OrderRepository orders,
                                     IPaymentService paymentService, MercadoPagoAlerts alerts,
                                     CustomerNotifier customerNotifier, EntityManager entityManager,
                                     PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.client = client;
        this.checkouts = checkouts;
        this.transactions = transactions;
        this.adjustments = adjustments;
        this.orders = orders;
        this.paymentService = paymentService;
        this.alerts = alerts;
        this.customerNotifier = customerNotifier;
        this.entityManager = entityManager;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public static boolean isValidId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    /** Resultado de aplicar la respuesta: ademas, si la order de Mercado Pago ya no deberia poder pagarse. */
    private record Applied(MercadoPagoVerdict verdict, boolean shouldBeClosed) {
    }

    /**
     * Consulta la order a Mercado Pago y aplica lo que informa. Si esta abierta pero ya no corresponde (pedido
     * cancelado o vencido, enlace reemplazado, otro medio de pago), la cancela en Mercado Pago.
     *
     * @throws MercadoPagoUnavailableException si no se pudo consultar: no se cambia nada
     */
    public MercadoPagoVerdict process(String mpOrderId) {
        if (!isValidId(mpOrderId)) {
            return MercadoPagoVerdict.UNKNOWN_ORDER;
        }
        RemoteOrder remote;
        try {
            remote = client.getOrder(mpOrderId);
        } catch (MercadoPagoUnavailableException e) {
            if (e.getReason() == Reason.NOT_FOUND) {
                touch(mpOrderId);
            }
            throw e;
        }

        Applied applied = transaction.execute(status -> apply(remote));
        if (applied.verdict() == MercadoPagoVerdict.UNKNOWN_ORDER) {
            reportUnassociated(remote);
        }
        if (applied.verdict() == MercadoPagoVerdict.OPEN && applied.shouldBeClosed()) {
            return cancelRemoteIfOpen(mpOrderId);
        }
        return applied.verdict();
    }

    /**
     * Cancela en Mercado Pago una order que no tiene ningun pago en curso y vuelve a consultarla. Si Mercado Pago dice
     * que ya no se puede cancelar (alguien esta pagando), el resultado lo decide la nueva consulta.
     */
    public MercadoPagoVerdict cancelRemoteIfOpen(String mpOrderId) {
        requestCancel(mpOrderId);
        return refresh(mpOrderId);
    }

    /**
     * Cancela y confirma: true solo si Mercado Pago acepto la cancelacion y la consulta posterior la da por cerrada sin
     * cobro. Con un 409, o si sigue abierta, no hay certeza y quien pregunta no debe cambiar nada.
     */
    public boolean cancelAndConfirm(String mpOrderId) {
        MercadoPagoClient.CancelResult result = requestCancel(mpOrderId);
        MercadoPagoVerdict verdict = refresh(mpOrderId);
        return result == MercadoPagoClient.CancelResult.CANCELED && verdict == MercadoPagoVerdict.CLOSED;
    }

    private MercadoPagoClient.CancelResult requestCancel(String mpOrderId) {
        // Clave fija por order: repetir la cancelacion es idempotente.
        UUID key = UUID.nameUUIDFromBytes(("cancel:" + mpOrderId).getBytes(StandardCharsets.UTF_8));
        return client.cancelOrder(mpOrderId, key);
    }

    private MercadoPagoVerdict refresh(String mpOrderId) {
        RemoteOrder remote = client.getOrder(mpOrderId);
        return transaction.execute(status -> apply(remote)).verdict();
    }

    /**
     * Consulta ahora, aplica lo que informe y dice por que ese cobro no se puede aceptar. Vacio si sigue aprobado y
     * coincide con el pedido en cuenta, referencia, moneda e importe.
     */
    Optional<String> chargeProblem(String mpOrderId, String mpPaymentId) {
        process(mpOrderId);
        RemoteOrder remote = client.getOrder(mpOrderId);
        return transaction.execute(status -> {
            MercadoPagoOrderEntity local = checkouts.findByMpOrderId(mpOrderId).orElseThrow();
            String mismatch = mismatch(remote, local, local.getPayment().getOrder());
            if (mismatch != null) {
                return Optional.of("El cobro no coincide con el pedido (" + mismatch + "): no se puede aceptar. "
                        + "Devolvelo desde el panel de Mercado Pago.");
            }
            boolean stillCharged = "processed".equals(remote.status())
                    && !MercadoPagoReturns.returnedOrDisputed(remote, mpPaymentId)
                    && remote.payments().stream().anyMatch(p -> mpPaymentId.equals(p.id())
                    && "processed".equals(p.status())
                    && p.paidAmount() != null && p.paidAmount().compareTo(local.getAmount()) == 0);
            return stillCharged ? Optional.<String>empty() : Optional.of("Mercado Pago no confirma este cobro por el "
                    + "importe completo y sin devoluciones: no se puede aceptar.");
        });
    }

    /**
     * Mercado Pago tiene un pago en una order que no es de ningun pedido. No se asocia por parecido ni se toca nada: se
     * avisa una vez (y otra si despues figura cobrada).
     */
    private void reportUnassociated(RemoteOrder remote) {
        // Una order recien creada puede avisar antes de que se guarde: sin intentos de pago no hay dinero en juego.
        if (remote.payments().isEmpty()) {
            return;
        }
        boolean charged = remote.payments().stream().anyMatch(p -> "processed".equals(p.status()));
        String text = "Mercado Pago informó una order que no está asociada a ningún pedido (order " + remote.id()
                + ", referencia " + cut(remote.externalReference(), 64) + ", importe " + remote.totalAmount() + " "
                + cut(remote.currency(), 8) + ", estado " + cut(remote.status(), 32) + "). No se modificó ningún pedido: "
                + "revisala en el panel de Mercado Pago" + (charged ? " y, si corresponde, devolvé el cobro." : ".");
        synchronized (unassociatedAlerts) {
            transaction.executeWithoutResult(status ->
                    alerts.unassociated("UNASSOCIATED:" + remote.id() + ":" + charged, text));
        }
    }

    /**
     * La conciliacion no pudo verificar la order: pasa al final de la cola y, si ya es vieja y no tiene estado final, se
     * avisa al personal una sola vez.
     */
    void verificationFailed(String mpOrderId) {
        onLockedAttempt(mpOrderId, (local, order) -> {
            local.setUpdatedAt(AppTime.now());
            String status = local.getMpStatus();
            boolean open = status == null || !(ENDED.contains(status) || "processed".equals(status)
                    || "charged_back".equals(status));
            if (open && local.getCreatedAt().isBefore(AppTime.now().minus(UNVERIFIABLE_AFTER))) {
                alerts.alert(order, "UNVERIFIABLE:" + mpOrderId, "No se pudo verificar en Mercado Pago un pago de "
                        + local.getAmount() + " " + local.getCurrency() + " (order " + mpOrderId + "). Se va a volver a "
                        + "intentar. El pedido y su stock se conservan: si sigue así, revisalo en Mercado Pago.");
            }
        });
    }

    void reportGivenUp(String mpOrderId) {
        onLockedAttempt(mpOrderId, (local, order) -> alerts.alert(order, "GIVEN-UP:" + mpOrderId,
                "El pago en Mercado Pago (order " + mpOrderId + ") sigue sin estado final y ya no se consulta solo. "
                        + "Revisalo en Mercado Pago y usá Verificar."));
    }

    /** El pedido vencio hace rato y no se cancela porque no se sabe que paso con el dinero. */
    void reportRetained(UUID orderId) {
        transaction.executeWithoutResult(status -> orders.findByExternalIdForUpdate(orderId).ifPresent(order -> {
            if (order.getStatus() == OrderStatus.PENDING_PAYMENT && order.getExpiresAt() != null
                    && order.getExpiresAt().isBefore(AppTime.now().minus(RETAINED_AFTER))) {
                alerts.alert(order, "RETAINED", "Venció hace más de 24 horas y sigue reteniendo stock porque su pago en "
                        + "Mercado Pago no está resuelto. Verificalo o devolvé el cobro desde Mercado Pago.");
            }
        }));
    }

    private void onLockedAttempt(String mpOrderId,
                                 java.util.function.BiConsumer<MercadoPagoOrderEntity, OrderEntity> action) {
        transaction.executeWithoutResult(status -> checkouts.findByMpOrderId(mpOrderId).ifPresent(found -> {
            Long checkoutId = found.getId();
            UUID orderId = found.getPayment().getOrder().getExternalId();
            entityManager.clear();
            OrderEntity order = orders.findByExternalIdForUpdate(orderId).orElseThrow();
            action.accept(checkouts.findById(checkoutId).orElseThrow(), order);
        }));
    }

    /** Para que el lote de conciliacion no vuelva siempre a la misma order que no se encuentra. */
    private void touch(String mpOrderId) {
        transaction.executeWithoutResult(status ->
                checkouts.findByMpOrderId(mpOrderId).ifPresent(local -> local.setUpdatedAt(AppTime.now())));
    }

    // ------------------------------------------------------------ aplicacion (con el pedido bloqueado)

    private Applied apply(RemoteOrder remote) {
        MercadoPagoOrderEntity found = checkouts.findByMpOrderId(remote.id()).orElse(null);
        if (found == null) {
            log.warn("Mercado Pago informo una order que no es de este sistema");
            return new Applied(MercadoPagoVerdict.UNKNOWN_ORDER, false);
        }
        Long checkoutId = found.getId();
        UUID orderId = found.getPayment().getOrder().getExternalId();

        // Se bloquea el pedido y se vuelve a leer todo: en una peticion web la sesion de JPA puede traer datos viejos.
        entityManager.clear();
        OrderEntity order = orders.findByExternalIdForUpdate(orderId).orElseThrow();
        MercadoPagoOrderEntity local = checkouts.findById(checkoutId).orElseThrow();
        PaymentEntity payment = local.getPayment();
        LocalDateTime now = AppTime.now();

        LocalDateTime remoteUpdated = remote.lastUpdated() == null ? null
                : LocalDateTime.ofInstant(remote.lastUpdated(), AppTime.ARGENTINA).truncatedTo(ChronoUnit.MICROS);
        // Sin fecha no se puede saber si es mas vieja que la guardada: tampoco se aplica.
        if (local.getMpUpdatedAt() != null
                && (remoteUpdated == null || remoteUpdated.isBefore(local.getMpUpdatedAt()))) {
            local.setUpdatedAt(now);
            return new Applied(MercadoPagoVerdict.STALE, false);
        }

        String mismatch = mismatch(remote, local, order);
        if (mismatch != null) {
            log.warn("La order {} no coincide con el pedido: {}", remote.id(), mismatch);
            alerts.alert(order, "MISMATCH:" + remote.id(), "Mercado Pago informó una order que no coincide con el pedido ("
                    + mismatch + "). Esperado: " + local.getAmount() + " " + local.getCurrency() + "; informado: "
                    + remote.totalAmount() + " " + cut(remote.currency(), 8) + ". No se aplicó ningún cambio: revisalo en "
                    + "Gestión de pagos o en Mercado Pago.");
            // La order es una de las nuestras: lo cobrado se registra para que el personal lo vea, sin aplicarlo.
            local.setMpStatusDetail(cut(MercadoPagoMismatch.detail(mismatch,
                    "moneda".equals(mismatch) ? remote.currency() : null), 64));
            if (remoteUpdated != null) {
                local.setMpUpdatedAt(remoteUpdated);
            }
            // Se consulto aunque no se aplique: si no, quedaria siempre primera en la cola de la conciliacion.
            local.setUpdatedAt(now);
            boolean verified = !MercadoPagoMismatch.isUnverified(local.getMpStatusDetail());
            // Solo el cobro que ya habia pagado el pedido queda fuera; si se pago por otro medio, es un cobro de mas.
            String approving = payment.getPaymentStatus() == PaymentStatus.APPROVED
                    && payment.getPaymentMethod() == PaymentMethod.MERCADO_PAGO ? approvingPayment(payment) : null;
            recordPayments(remote, local, payment, order, now).stream()
                    .filter(t -> "processed".equals(t.getStatus()))
                    .filter(t -> !t.getMpPaymentId().equals(approving))
                    .forEach(t -> flagForReview(order, t, verified));
            resolveReturned(order, payment);
            recordAdjustments(remote.refunds(), MercadoPagoAdjustmentEntity.Kind.REFUND, order, payment, now);
            recordAdjustments(remote.chargebacks(), MercadoPagoAdjustmentEntity.Kind.CHARGEBACK, order, payment, now);
            // Devuelta o terminada sin cobro: el intento se cierra, para no dejar el pedido trabado.
            boolean charged = remote.payments().stream().anyMatch(rp -> "processed".equals(rp.status()));
            if (!charged && remote.status() != null && ENDED.contains(remote.status())) {
                local.setMpStatus(remote.status());
                return new Applied(close(local, payment), false);
            }
            return new Applied(MercadoPagoVerdict.REVIEW, false);
        }

        local.setMpStatus(cut(remote.status(), 32));
        local.setMpStatusDetail(cut(remote.statusDetail(), 64));
        if (remoteUpdated != null) {
            local.setMpUpdatedAt(remoteUpdated);
        }
        local.setUpdatedAt(now);

        List<MercadoPagoTransactionEntity> recorded = recordPayments(remote, local, payment, order, now);
        recordAdjustments(remote.refunds(), MercadoPagoAdjustmentEntity.Kind.REFUND, order, payment, now);
        recordAdjustments(remote.chargebacks(), MercadoPagoAdjustmentEntity.Kind.CHARGEBACK, order, payment, now);
        resolveReturned(order, payment);
        reportLostCharge(remote, order, payment, recorded);

        MercadoPagoVerdict verdict = decide(remote, local, payment, order, recorded, now);

        updateProcessing(local, order, verdict, now);

        boolean closed = order.getStatus() != OrderStatus.PENDING_PAYMENT
                || order.getExpiresAt() == null || !now.isBefore(order.getExpiresAt())
                || local.getStatus() == SUPERSEDED
                || payment.getPaymentMethod() != PaymentMethod.MERCADO_PAGO;
        return new Applied(verdict, closed);
    }

    /** Lo que tiene que coincidir con nuestro pedido para poder confiar en la order. */
    private String mismatch(RemoteOrder remote, MercadoPagoOrderEntity local, OrderEntity order) {
        if (!local.getExternalReference().equals(remote.externalReference())) {
            return "referencia";
        }
        if (remote.userId() == null || !remote.userId().equals(properties.active().collectorId())) {
            return "cuenta";
        }
        String application = properties.active().applicationId();
        if (!application.isEmpty() && remote.applicationId() != null && !application.equals(remote.applicationId())) {
            return "aplicacion";
        }
        if (!"ARS".equals(remote.currency())) {
            return "moneda";
        }
        if (remote.totalAmount() == null || remote.totalAmount().compareTo(local.getAmount()) != 0
                || local.getAmount().compareTo(order.getTotal()) != 0) {
            return "importe";
        }
        return null;
    }

    private List<MercadoPagoTransactionEntity> recordPayments(RemoteOrder remote, MercadoPagoOrderEntity local,
                                                              PaymentEntity payment, OrderEntity order, LocalDateTime now) {
        java.util.ArrayList<MercadoPagoTransactionEntity> recorded = new java.util.ArrayList<>();
        for (RemotePayment remotePayment : remote.payments()) {
            if (!isValidId(remotePayment.id()) || remotePayment.status() == null) {
                continue;
            }
            MercadoPagoTransactionEntity stored = transactions.findByMpPaymentId(remotePayment.id()).orElse(null);
            if (stored != null && !stored.getPayment().getId().equals(payment.getId())) {
                alerts.alert(order, "FOREIGN-PAYMENT:" + remotePayment.id(),
                        "Un pago de Mercado Pago figura en otro pedido. No se aplicó nada: revisalo.");
                continue;
            }
            if (stored == null) {
                stored = MercadoPagoTransactionEntity.builder()
                        .payment(payment)
                        .order(local)
                        .mpPaymentId(remotePayment.id())
                        .amount(remotePayment.amount() == null ? local.getAmount() : remotePayment.amount())
                        .requiresReview(false)
                        .createdAt(now)
                        .build();
            }
            stored.setStatus(cut(remotePayment.status(), 32));
            stored.setStatusDetail(cut(remotePayment.statusDetail(), 64));
            stored.setPaidAmount(remotePayment.paidAmount());
            stored.setUpdatedAt(now);
            recorded.add(transactions.save(stored));
        }
        transactions.flush();
        return recorded;
    }

    /** Un cobro en revision que Mercado Pago ya devolvio: sus alertas dejan de estar pendientes. */
    private void resolveReturned(OrderEntity order, PaymentEntity payment) {
        transactions.findByPayment_IdOrderById(payment.getId()).stream()
                .filter(t -> t.isRequiresReview() && !"processed".equals(t.getStatus()))
                .forEach(t -> alerts.resolveCharge(order, t.getMpPaymentId()));
    }

    /**
     * El pedido figura pagado con Mercado Pago pero ya no queda ningun cobro aprobado y no lo explica un reembolso ni un
     * contracargo (esos se avisan aparte).
     */
    private void reportLostCharge(RemoteOrder remote, OrderEntity order, PaymentEntity payment,
                                  List<MercadoPagoTransactionEntity> recorded) {
        if (payment.getPaymentStatus() != PaymentStatus.APPROVED
                || payment.getPaymentMethod() != PaymentMethod.MERCADO_PAGO
                || recorded.isEmpty() || !remote.refunds().isEmpty() || !remote.chargebacks().isEmpty()
                || transactions.findByPayment_IdOrderById(payment.getId()).stream()
                .anyMatch(t -> "processed".equals(t.getStatus()))) {
            return;
        }
        alerts.alert(order, "DIFF:" + remote.id(), "El pedido figura pagado, pero Mercado Pago ahora informa el cobro como "
                + cut(recorded.get(0).getStatus(), 32) + " (order " + remote.id() + "). El pedido y el stock no cambiaron: "
                + "revisalo en el panel de Mercado Pago.");
    }

    /** Reembolsos y contracargos: se registran y se avisa al personal. Nunca tocan el stock ni el pedido. */
    private void recordAdjustments(List<RemoteAdjustment> remoteAdjustments, MercadoPagoAdjustmentEntity.Kind kind,
                                   OrderEntity order, PaymentEntity payment, LocalDateTime now) {
        for (RemoteAdjustment remoteAdjustment : remoteAdjustments) {
            if (!isValidId(remoteAdjustment.id())) {
                continue;
            }
            String status = cut(remoteAdjustment.status() == null ? "unknown" : remoteAdjustment.status(), 32);
            MercadoPagoAdjustmentEntity stored = adjustments
                    .findByKindAndMpAdjustmentId(kind, remoteAdjustment.id()).orElse(null);

            boolean changed;
            if (stored == null) {
                stored = MercadoPagoAdjustmentEntity.builder()
                        .payment(payment)
                        .kind(kind)
                        .mpAdjustmentId(remoteAdjustment.id())
                        .createdAt(now)
                        .build();
                changed = true;
            } else {
                changed = !status.equals(stored.getStatus());
            }
            stored.setMpPaymentId(cut(remoteAdjustment.paymentId(), 64));
            stored.setAmount(remoteAdjustment.amount());
            stored.setStatus(status);
            stored.setUpdatedAt(now);
            adjustments.save(stored);

            if (changed) {
                alerts.alert(order, kind + ":" + remoteAdjustment.id() + ":" + status,
                        describe(kind, status, remoteAdjustment.amount(), order.getTotal())
                                + " El stock y el pedido no cambiaron: revisalo en el panel de Mercado Pago.");
            }
        }
        adjustments.flush();
    }

    private static String describe(MercadoPagoAdjustmentEntity.Kind kind, String status, java.math.BigDecimal amount,
                                   java.math.BigDecimal total) {
        String money = amount == null ? "" : " por $" + amount;
        if (kind == MercadoPagoAdjustmentEntity.Kind.CHARGEBACK) {
            return "Mercado Pago informó un contracargo (estado " + status + ")" + money + ".";
        }
        if (!MercadoPagoReturns.counts(status)) {
            return "Falló un reembolso en Mercado Pago (estado " + status + ")" + money
                    + ": ese dinero no se devolvió.";
        }
        String size = amount != null && total != null && amount.compareTo(total) < 0 ? " parcial" : "";
        return "Mercado Pago informó un reembolso" + size + " (estado " + status + ")" + money
                + (size.isEmpty() ? "." : " de un pedido de $" + total + ".");
    }

    private MercadoPagoVerdict decide(RemoteOrder remote, MercadoPagoOrderEntity local, PaymentEntity payment,
                                      OrderEntity order, List<MercadoPagoTransactionEntity> recorded, LocalDateTime now) {
        String status = remote.status() == null ? "" : remote.status();
        boolean inFlight = remote.payments().stream().anyMatch(p -> p.status() == null || !FINAL_PAYMENT.contains(p.status()));

        switch (status) {
            case "processed":
                return approve(remote, local, payment, order, recorded);
            case "processing":
                return MercadoPagoVerdict.IN_FLIGHT;
            case "created":
            case "action_required": {
                boolean waiting = "created".equals(status) || "waiting_payment".equals(remote.statusDetail());
                return !inFlight && waiting ? MercadoPagoVerdict.OPEN : MercadoPagoVerdict.IN_FLIGHT;
            }
            case "failed":
            case "canceled":
            case "expired":
                if (inFlight) {
                    return MercadoPagoVerdict.IN_FLIGHT;
                }
                return close(local, payment);
            case "refunded":
            case "charged_back":
                // El dinero ya volvio o esta en disputa: lo informan los ajustes. No se aprueba nada.
                return close(local, payment);
            default:
                log.warn("Estado de order desconocido en Mercado Pago: {}", cut(status, 32));
                return MercadoPagoVerdict.IN_FLIGHT;
        }
    }

    private MercadoPagoVerdict approve(RemoteOrder remote, MercadoPagoOrderEntity local, PaymentEntity payment,
                                       OrderEntity order, List<MercadoPagoTransactionEntity> recorded) {
        MercadoPagoTransactionEntity paid = recorded.stream()
                .filter(t -> "processed".equals(t.getStatus()))
                .findFirst().orElse(null);
        if (paid == null) {
            log.warn("La order {} figura procesada pero sin un pago procesado", remote.id());
            return MercadoPagoVerdict.IN_FLIGHT;
        }

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED) {
            // Ya estaba aprobado. Si lo aprobo otro medio, o hay otro cobro de Mercado Pago, el cliente pago dos veces.
            // Si lo pago Mercado Pago, sobran los cobros que no sean el que lo aprobo; si lo pago otro medio, todos.
            // Reprocesar el aviso del cobro que lo aprobo no lo marca como sobrante.
            String approving = payment.getPaymentMethod() == PaymentMethod.MERCADO_PAGO
                    ? approvingPayment(payment) : null;
            List<MercadoPagoTransactionEntity> extras = recorded.stream()
                    .filter(t -> "processed".equals(t.getStatus()) && !t.getMpPaymentId().equals(approving))
                    .toList();
            extras.forEach(extra -> {
                flagForReview(order, extra, true);
                alerts.alert(order, "DOUBLE:" + extra.getMpPaymentId(), "El pedido ya estaba pagado y Mercado Pago "
                        + "informó otro cobro. Resolvelo en Gestión de pagos, pestaña Cobros a revisar.");
            });
            return extras.isEmpty() ? MercadoPagoVerdict.PAID : MercadoPagoVerdict.PAID_NOT_APPLIED;
        }

        if (payment.getPaymentMethod() != PaymentMethod.MERCADO_PAGO) {
            flagForReview(order, paid, true);
            alerts.alert(order, "OTHER-METHOD:" + paid.getMpPaymentId(),
                    "El cliente pagó con Mercado Pago pero el pedido tiene otro medio de pago. No se aplicó el pago: "
                            + "revisalo y, si corresponde, devolvelo desde el panel de Mercado Pago.");
            return MercadoPagoVerdict.PAID_NOT_APPLIED;
        }

        // Con una devolucion, aunque sea parcial, o un contracargo, no se da el pedido por pagado.
        if (order.getStatus() == OrderStatus.PENDING_PAYMENT
                && MercadoPagoReturns.returnedOrDisputed(remote, paid.getMpPaymentId())) {
            flagForReview(order, paid, true);
            alerts.alert(order, "RETURNED:" + paid.getMpPaymentId(), "Mercado Pago cobró el pedido pero informa una "
                    + "devolución. No se aplicó el pago: resolvelo en Gestión de pagos, pestaña Cobros a revisar.");
            return MercadoPagoVerdict.REVIEW;
        }

        if (paid.getPaidAmount() == null || paid.getPaidAmount().compareTo(local.getAmount()) != 0) {
            flagForReview(order, paid, true);
            alerts.alert(order, "AMOUNT:" + paid.getMpPaymentId(),
                    "El importe cobrado por Mercado Pago no coincide con el del pedido. No se aplicó el pago: revisalo.");
            return MercadoPagoVerdict.REVIEW;
        }

        // El vencimiento del plazo no descarta el cobro: solo un pedido que ya no esta pendiente.
        PaymentResolution resolution = paymentService.approveMercadoPago(order.getExternalId());
        if (resolution == PaymentResolution.TOO_LATE) {
            flagForReview(order, paid, true);
            alerts.alert(order, "LATE:" + paid.getMpPaymentId(),
                    "Mercado Pago cobró un pedido que ya estaba cancelado. El pedido no se reactivó: resolvelo en "
                            + "Gestión de pagos, pestaña Cobros a revisar.");
            return MercadoPagoVerdict.PAID_NOT_APPLIED;
        }
        // Si antes habia quedado en revision (datos que despues coincidieron), aplicarlo cierra el caso.
        paid.setRequiresReview(false);
        return MercadoPagoVerdict.PAID;
    }

    /** El cobro que aprobo el pedido: el primero procesado que no quedo en revision. */
    private String approvingPayment(PaymentEntity payment) {
        return transactions.findByPayment_IdOrderById(payment.getId()).stream()
                .filter(t -> "processed".equals(t.getStatus()) && !t.isRequiresReview())
                .map(MercadoPagoTransactionEntity::getMpPaymentId)
                .findFirst().orElse(null);
    }

    private void flagForReview(OrderEntity order, MercadoPagoTransactionEntity transactionEntity, boolean verified) {
        if (!transactionEntity.isRequiresReview()) {
            transactionEntity.setRequiresReview(true);
            customerNotifier.paymentUnderReview(order, verified);
        }
    }

    /** Termino sin cobrar: el intento cae y el pedido sigue pendiente, para que el cliente pueda reintentar. */
    private MercadoPagoVerdict close(MercadoPagoOrderEntity local, PaymentEntity payment) {
        boolean active = local.getStatus() == CREATING || local.getStatus() == READY || local.getStatus() == UNCONFIRMED;
        if (payment.getPaymentStatus() != PaymentStatus.APPROVED && active) {
            local.setStatus(SUPERSEDED);
            checkouts.flush();
            if (payment.getPaymentMethod() == PaymentMethod.MERCADO_PAGO) {
                paymentService.reject(payment.getOrder().getExternalId());
            }
        }
        return MercadoPagoVerdict.CLOSED;
    }

    /** Controla cuanto lleva en curso: a las 48 horas se avisa una sola vez, pero nunca se cancela. */
    private void updateProcessing(MercadoPagoOrderEntity local, OrderEntity order, MercadoPagoVerdict verdict,
                                  LocalDateTime now) {
        if (verdict != MercadoPagoVerdict.IN_FLIGHT) {
            local.setProcessingSince(null);
            return;
        }
        if (local.getProcessingSince() == null) {
            local.setProcessingSince(now);
        }
        if (local.getStaffAlertedAt() == null && !now.isBefore(local.getProcessingSince().plus(LONG_PROCESSING))) {
            local.setStaffAlertedAt(now);
            alerts.alert(order, "PROCESSING-48H:" + local.getMpOrderId(),
                    "El pago en Mercado Pago lleva más de 48 horas en proceso. El pedido y su stock se conservan: "
                            + "revisalo en el panel de Mercado Pago.");
        }
    }

    private static String cut(String value, int max) {
        return value == null ? null : value.length() <= max ? value : value.substring(0, max);
    }
}
