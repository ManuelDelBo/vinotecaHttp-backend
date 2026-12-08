package com.utn.corralon.features.payment.service;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.exception.UnauthorizedException;
import com.utn.corralon.features.notifications.service.IEmailService;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.CancellationReason;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.mapper.OrderMapper;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.order.service.IOrderLifecycleService;
import com.utn.corralon.features.payment.dto.PaymentRequestDTO;
import com.utn.corralon.features.payment.dto.PaymentResponseDTO;
import com.utn.corralon.features.payment.entity.PaymentEntity;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.mapper.PaymentMapper;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class PaymentService implements IPaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final PaymentMapper paymentMapper;
    private final OrderMapper orderMapper;
    private final IEmailService emailService;
    private final IOrderLifecycleService orderLifecycleService;

    // Solo para pruebas controladas: con "true" se rechazan todos los pagos.
    // No se define en ningun archivo de configuracion; por defecto es "false".
    @Value("${app.payments.simulation.force-rejection:false}")
    private boolean forceRejection;

    @Override
    public PaymentResponseDTO pay(
            PaymentRequestDTO request,
            String username,
            boolean isAdmin) {

        // El lock serializa pago, cancelacion manual y vencimiento. La
        // revalidacion ocurre despues de obtenerlo.
        OrderEntity order = orderRepository.findByExternalIdForUpdate(request.getOrderId())
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Order not found with ID: ",
                                request.getOrderId()
                        ));

        // Verificar que la orden pertenezca al usuario autenticado
        if (!isAdmin && !order.getUser().getEmail().equals(username)) {
            throw new UnauthorizedException("You are not authorized to pay this order");
        }

        // Verificar que la orden esté pendiente de pago
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new BusinessRuleException("Order is not pending payment");
        }

        // Un pedido vencido no debe aceptar pagos. Se deja que el scheduler
        // lo cancele para no cancelar dentro de una transaccion que falla.
        if (isExpired(order, AppTime.now())) {
            throw new BusinessRuleException("Order has expired");
        }

        // Crear payment en estado PENDING
        PaymentEntity payment = PaymentEntity.builder()
                .order(order)
                .amount(order.getTotal())
                .paymentMethod(request.getPaymentMethod())
                .paymentStatus(PaymentStatus.PENDING)
                .createdAt(AppTime.now())
                .build();

        payment = paymentRepository.save(payment);

        // Simular pago
        PaymentStatus result = simulatePayment(request);

        // CASO APPROVED
        if (result == PaymentStatus.APPROVED) {

            payment.approve(AppTime.now());
            order.setStatus(OrderStatus.PAID);

            orderRepository.save(order);
            paymentRepository.save(payment);

            OrderResponseDTO orderDTO = orderMapper.toResponseDTO(order);

            // Compra confirmada: un solo correo, despues del commit (AfterCommitEmailService), con los datos
            // guardados del pedido y del pago. Como el pedido pasa a PAID una unica vez (con el lock de arriba),
            // un pago repetido falla antes de llegar aca y no genera otro correo.
            emailService.sendPurchaseConfirmationEmail(
                    order.getUser().getEmail(),
                    order.getUser().getName(),
                    orderDTO,
                    payment.getCreatedAt()
            );

            return paymentMapper.toDTO(payment);
        }

        // CASO REJECTED: la cancelacion (motivo + restauracion de stock)
        // queda centralizada en OrderLifecycleService y dentro de esta misma
        // transaccion.
        payment.setPaymentStatus(PaymentStatus.REJECTED);

        orderLifecycleService.cancelLockedOrder(
                order,
                CancellationReason.PAYMENT_REJECTED,
                resolveUserId(username)
        );

        paymentRepository.save(payment);

        return paymentMapper.toDTO(payment);
    }

    private boolean isExpired(OrderEntity order, LocalDateTime referenceTime) {
        return order.getExpiresAt() != null
                && !referenceTime.isBefore(order.getExpiresAt());
    }

    private Long resolveUserId(String username) {
        if (username == null) {
            return null;
        }
        return userRepository.findByEmail(username)
                .map(UserEntity::getId)
                .orElse(null);
    }

    // SIMULACIÓN DE PAGO
    // No hay una pasarela real: todo pago se aprueba, sea cual sea el metodo.
    // El rechazo queda unicamente para pruebas controladas, activando
    // app.payments.simulation.force-rejection o fijando el resultado en un
    // test (por eso el metodo es package-private).
    PaymentStatus simulatePayment(PaymentRequestDTO request) {

        return forceRejection
                ? PaymentStatus.REJECTED
                : PaymentStatus.APPROVED;
    }

    @Override
    public PaymentResponseDTO getByOrderId(
            UUID orderId,
            String username,
            boolean isAdmin) {

        PaymentEntity payment = paymentRepository.findByOrder_ExternalId(orderId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Payment not found for order ID: ",
                                orderId
                        ));

        // Verificar que el pago pertenezca a una orden del usuario autenticado
        if (!isAdmin && !payment.getOrder().getUser().getEmail().equals(username)) {
            throw new UnauthorizedException(
                    "You are not authorized to access this payment"
            );
        }

        return paymentMapper.toDTO(payment);
    }
}
