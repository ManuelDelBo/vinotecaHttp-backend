package com.utn.vinoteca.features.payment.service;

import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import com.utn.vinoteca.features.order.util.OrderExpirationPolicy;
import com.utn.vinoteca.features.payment.entity.TransferAccount;
import com.utn.vinoteca.features.payment.entity.TransferSettingsEntity;
import com.utn.vinoteca.features.payment.dto.TransferInstructionsDTO;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import lombok.extern.slf4j.Slf4j;
import com.utn.vinoteca.features.payment.entity.PaymentResolution;
import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.exception.UnauthorizedException;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.mapper.OrderMapper;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.payment.dto.PaymentRequestDTO;
import com.utn.vinoteca.features.payment.dto.PaymentResponseDTO;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.mapper.PaymentMapper;
import com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptGate;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.payment.repository.PaymentReviewRepository;
import com.utn.vinoteca.features.payment.entity.ReviewDecision;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class PaymentService implements IPaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;
    private final IEmailService emailService;
    private final TransferSettingsService transferSettings;
    private final PurchaseNotifier purchaseNotifier;
    private final PaymentReviewRepository reviewRepository;
    private final CustomerNotifier customerNotifier;
    private final MercadoPagoAttemptGate mercadoPagoGate;

    /**
     * Registra con que medio quiere pagar el cliente. NUNCA aprueba: el pedido sigue pendiente hasta una confirmacion
     * valida ({@link #approve}). Repetirlo, o cambiar de medio, reutiliza el mismo pago.
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PaymentResponseDTO pay(
            PaymentRequestDTO request,
            String username,
            boolean isAdmin) {

        if (!request.getPaymentMethod().isAvailableForNewPayments()) {
            throw new BusinessRuleException("Ese medio de pago no está disponible.");
        }

        // El lock serializa pago, cancelacion manual y vencimiento. La
        // revalidacion ocurre despues de obtenerlo.
        OrderEntity order = lockOrder(request.getOrderId());

        // Verificar que la orden pertenezca al usuario autenticado
        if (!isAdmin && !order.getUser().getEmail().equals(username)) {
            throw new UnauthorizedException("No tenés permiso para pagar este pedido.");
        }

        // Verificar que la orden esté pendiente de pago
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessRuleException("Este pedido ya no está pendiente de pago.");
        }

        // Un pedido vencido no debe aceptar pagos. Se deja que el scheduler
        // lo cancele para no cancelar dentro de una transaccion que falla.
        if (isExpired(order, AppTime.now())) {
            throw new BusinessRuleException("El plazo para pagar este pedido venció.");
        }

        // Con un intento de Mercado Pago sin resolver no se cambia de medio: se podria pagar dos veces.
        mercadoPagoGate.requireResolved(order.getExternalId());

        boolean transfer = request.getPaymentMethod() == PaymentMethod.TRANSFER;

        PaymentEntity payment = paymentRepository.findByOrder_ExternalId(order.getExternalId())
                .orElseGet(() -> PaymentEntity.builder()
                        .order(order)
                        .createdAt(AppTime.now())
                        .build());

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED) {
            throw new BusinessRuleException("Este pedido ya está pagado. No hace falta que vuelvas a pagarlo.");
        }

        // Quien ya declaro la transferencia no cambia de medio: puede haber dinero en camino.
        if (!transfer && payment.getTransferDeclaredAt() != null) {
            throw transferAlreadyDeclared();
        }

        if (!transfer && payment.getPaymentMethod() == PaymentMethod.TRANSFER
                && payment.getPaymentStatus() == PaymentStatus.PENDING) {
            payment.setTransferCancelledAt(AppTime.now());
        }

        // La cuenta se copia una sola vez: repetir la eleccion despues de un cambio de datos no la reemplaza.
        if (transfer && payment.getTransferAccount() == null) {
            TransferSettingsEntity settings = transferSettings.current().orElseThrow(PaymentService::transferUnavailable);
            payment.setTransferAccount(new TransferAccount(
                    settings.getHolder(), settings.getBank(), settings.getCbu(), settings.getAlias()));
        }

        payment.setAmount(order.getTotal());
        payment.setPaymentMethod(request.getPaymentMethod());
        payment.setPaymentStatus(PaymentStatus.PENDING);

        // El plazo de la transferencia se cuenta desde que se creo el pedido: repetir la eleccion o cambiar de medio no
        // lo estira. Nunca se acorta.
        if (transfer) {
            LocalDateTime deadline = OrderExpirationPolicy.calculateTransferExpiresAt(order.getCreatedAt());

            if (order.getExpiresAt() != null && order.getExpiresAt().isBefore(deadline)) {
                order.setExpiresAt(deadline);
                orderRepository.save(order);
            }
        }

        return paymentMapper.toDTO(paymentRepository.save(payment));
    }

    @Override
    @Transactional(readOnly = true)
    public TransferInstructionsDTO getTransferInstructions(UUID orderId, String username, boolean canReadAny) {

        PaymentEntity payment = findPayment(orderId);
        OrderEntity order = payment.getOrder();

        if (!canReadAny && !order.getUser().getEmail().equals(username)) {
            throw new UnauthorizedException("No tenés permiso para ver este pago.");
        }

        if (payment.getPaymentMethod() != PaymentMethod.TRANSFER
                || payment.getPaymentStatus() != PaymentStatus.PENDING
                || order.getStatus() != OrderStatus.PENDING_PAYMENT
                || (isExpired(order, AppTime.now()) && !payment.isAwaitingReview())) {
            throw new BusinessRuleException("Este pedido no tiene una transferencia pendiente.");
        }

        mercadoPagoGate.requireNoCharge(orderId);

        TransferAccount account = payment.getTransferAccount();
        // El WhatsApp es el vigente: los comprobantes tienen que llegar al numero que se atiende hoy.
        TransferSettingsEntity settings = transferSettings.current().orElse(null);

        if (account == null || settings == null) {
            throw transferUnavailable();
        }

        return new TransferInstructionsDTO(
                order.getExternalId(),
                TransferMessage.orderNumber(order.getExternalId()),
                payment.getAmount(),
                account.getHolder(),
                account.getBank(),
                account.getCbu(),
                account.getAlias(),
                order.getExpiresAt(),
                TransferMessage.whatsappUrl(
                        settings.getWhatsapp(), order.getExternalId(), payment.getAmount()),
                payment.getTransferDeclaredAt()
        );
    }

    @Override
    public PaymentResponseDTO declareTransfer(UUID orderId, String username, boolean isAdmin) {

        PaymentEntity payment = lockTransfer(orderId, username, isAdmin);

        if (payment.getPaymentStatus() != PaymentStatus.PENDING) {
            throw new BusinessRuleException("Este pedido no tiene una transferencia pendiente.");
        }

        mercadoPagoGate.requireNoCharge(orderId);

        // Repetirlo (doble clic, reintento) conserva la primera fecha. El pedido y su plazo no cambian.
        if (payment.getTransferDeclaredAt() == null) {
            payment.setTransferDeclaredAt(AppTime.now());
            paymentRepository.save(payment);
            customerNotifier.transferDeclared(payment.getOrder(), (int) reviewRepository
                    .countByPayment_IdAndDecision(payment.getId(), ReviewDecision.REJECTED));
        }

        return paymentMapper.toDTO(payment);
    }

    @Override
    public PaymentResponseDTO cancelTransfer(UUID orderId, String username, boolean isAdmin) {

        PaymentEntity payment = lockTransfer(orderId, username, isAdmin);

        if (payment.getTransferDeclaredAt() != null) {
            throw transferAlreadyDeclared();
        }

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED) {
            throw new BusinessRuleException("Este pedido ya está pagado. No hace falta que vuelvas a pagarlo.");
        }

        // Solo cae el intento de pago: el pedido sigue pendiente, con su stock reservado y el mismo plazo.
        if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
            payment.setPaymentStatus(PaymentStatus.REJECTED);
            payment.setTransferCancelledAt(AppTime.now());
            paymentRepository.save(payment);
        }

        return paymentMapper.toDTO(payment);
    }

    /** Bloquea el pedido y devuelve su pago por transferencia, si quien pide es el dueño y el pedido sigue vigente. */
    private PaymentEntity lockTransfer(UUID orderId, String username, boolean isAdmin) {

        OrderEntity order = lockOrder(orderId);

        if (!isAdmin && !order.getUser().getEmail().equals(username)) {
            throw new UnauthorizedException("No tenés permiso para pagar este pedido.");
        }

        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessRuleException("Este pedido ya no está pendiente de pago.");
        }

        PaymentEntity payment = findPayment(orderId);

        if (isExpired(order, AppTime.now()) && !payment.isAwaitingReview()) {
            throw new BusinessRuleException("El plazo para pagar este pedido venció.");
        }

        if (payment.getPaymentMethod() != PaymentMethod.TRANSFER) {
            throw new BusinessRuleException("Este pedido no tiene una transferencia pendiente.");
        }

        return payment;
    }

    @Override
    public PaymentResolution approve(UUID orderId) {

        OrderEntity order = lockOrder(orderId);
        PaymentEntity payment = findPayment(orderId);

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED && order.getStatus() == OrderStatus.PAID) {
            return PaymentResolution.ALREADY_APPLIED;
        }

        // Un pedido cancelado o vencido no revive: su stock ya se devolvio o esta por devolverse.
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT
                || (isExpired(order, AppTime.now()) && !payment.isAwaitingReview())) {
            log.warn("Aprobacion tardia del pago del pedido {}: no se aplica", orderId);
            return PaymentResolution.TOO_LATE;
        }

        // Un intento rechazado o dado de baja no se aprueba: el cliente tiene que volver a elegir como pagar.
        if (payment.getPaymentStatus() != PaymentStatus.PENDING) {
            log.warn("Aprobacion de un pago no pendiente del pedido {}: no se aplica", orderId);
            return PaymentResolution.TOO_LATE;
        }

        applyApproval(order, payment);
        return PaymentResolution.APPLIED;
    }

    @Override
    public PaymentResolution approveMercadoPago(UUID orderId) {

        OrderEntity order = lockOrder(orderId);
        PaymentEntity payment = findPayment(orderId);

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED && order.getStatus() == OrderStatus.PAID) {
            return PaymentResolution.ALREADY_APPLIED;
        }

        // Mientras el pedido siga pendiente su stock esta reservado: un cobro verificado vale aunque haya vencido.
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT
                || payment.getPaymentStatus() == PaymentStatus.APPROVED
                || payment.getPaymentMethod() != PaymentMethod.MERCADO_PAGO) {
            return PaymentResolution.TOO_LATE;
        }

        applyApproval(order, payment);
        return PaymentResolution.APPLIED;
    }

    @Override
    public void acceptReviewedCharge(UUID orderId) {

        OrderEntity order = lockOrder(orderId);
        PaymentEntity payment = findPayment(orderId);

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED || order.getStatus() == OrderStatus.PAID) {
            throw new BusinessRuleException("Este pedido ya está pagado. No hace falta que vuelvas a pagarlo.");
        }

        payment.setPaymentMethod(PaymentMethod.MERCADO_PAGO);
        payment.setAmount(order.getTotal());
        order.setCancellationReason(null);
        order.setCancelledAt(null);
        applyApproval(order, payment);
    }

    private void applyApproval(OrderEntity order, PaymentEntity payment) {
        payment.approve(AppTime.now());
        order.setStatus(OrderStatus.PAID);
        orderRepository.save(order);
        paymentRepository.save(payment);
        purchaseNotifier.purchaseConfirmed(order);
        customerNotifier.purchaseConfirmed(order);

        // Compra confirmada: un solo correo, despues del commit (AfterCommitEmailService). Como el pedido pasa a
        // PAID una unica vez (con el lock de arriba), una aprobacion repetida no genera otro correo.
        emailService.sendPurchaseConfirmationEmail(
                order.getUser().getEmail(),
                order.getUser().getName(),
                orderMapper.toResponseDTO(order),
                payment.getApprovedAt()
        );
    }

    @Override
    public PaymentResolution reject(UUID orderId) {

        OrderEntity order = lockOrder(orderId);
        PaymentEntity payment = findPayment(orderId);

        if (payment.getPaymentStatus() == PaymentStatus.REJECTED) {
            return PaymentResolution.ALREADY_APPLIED;
        }

        if (payment.getPaymentStatus() == PaymentStatus.APPROVED || order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            return PaymentResolution.TOO_LATE;
        }

        // El pedido sigue pendiente y conserva el stock: el cliente puede reintentar hasta que venza.
        payment.setPaymentStatus(PaymentStatus.REJECTED);
        paymentRepository.save(payment);

        return PaymentResolution.APPLIED;
    }

    private static BusinessRuleException transferUnavailable() {
        return new BusinessRuleException("La transferencia bancaria no está disponible en este momento.");
    }

    private static BusinessRuleException transferAlreadyDeclared() {
        return new BusinessRuleException(
                "Ya informaste la transferencia. No cambies el medio de pago: comunicate con la vinoteca.");
    }

    private OrderEntity lockOrder(UUID orderId) {
        return orderRepository.findByExternalIdForUpdate(orderId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "No encontramos el pedido: ",
                                orderId
                        ));
    }

    private PaymentEntity findPayment(UUID orderId) {
        return paymentRepository.findByOrder_ExternalId(orderId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "No encontramos el pago del pedido: ",
                                orderId
                        ));
    }

    private boolean isExpired(OrderEntity order, LocalDateTime referenceTime) {
        return order.getExpiresAt() != null
                && !referenceTime.isBefore(order.getExpiresAt());
    }

    @Override
    public PaymentResponseDTO getByOrderId(
            UUID orderId,
            String username,
            boolean isAdmin) {

        PaymentEntity payment = paymentRepository.findByOrder_ExternalId(orderId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "No encontramos el pago del pedido: ",
                                orderId
                        ));

        // Verificar que el pago pertenezca a una orden del usuario autenticado
        if (!isAdmin && !payment.getOrder().getUser().getEmail().equals(username)) {
            throw new UnauthorizedException(
                    "You are not authorized to access this payment"
            );
        }

        PaymentResponseDTO dto = paymentMapper.toDTO(payment);

        // Si el personal rechazo la transferencia, el cliente ve el motivo hasta que vuelva a elegir como pagar.
        if (payment.getPaymentStatus() != PaymentStatus.REJECTED || payment.getTransferCancelledAt() != null) {
            return dto;
        }

        return reviewRepository.findByPaymentIdOrderByIdDesc(payment.getId()).stream()
                .findFirst()
                .filter(review -> review.getDecision() == ReviewDecision.REJECTED)
                .map(review -> dto.withRejectionReason(review.getReason()))
                .orElse(dto);
    }
}
