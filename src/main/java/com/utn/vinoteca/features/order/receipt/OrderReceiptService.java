package com.utn.vinoteca.features.order.receipt;

import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.orderItem.entity.OrderItemEntity;
import com.utn.vinoteca.features.payment.entity.ApprovalDateSource;
import com.utn.vinoteca.features.payment.entity.PaymentEntity;
import com.utn.vinoteca.features.payment.entity.PaymentMethod;
import com.utn.vinoteca.features.payment.entity.PaymentStatus;
import com.utn.vinoteca.features.payment.repository.PaymentRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.service.UserPurgeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Comprobante de compra interno (no es una factura). Se genera a pedido, no se guarda ni se envia, y no modifica nada.
 *
 * <p>No usa OrderItemMapper: ese completa los nombres que faltan con los actuales del producto, y un comprobante no
 * puede presentar un dato de hoy como si fuera el de la compra.</p>
 */
@Service
@RequiredArgsConstructor
public class OrderReceiptService {

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final OrderReceiptPdfRenderer renderer;

    public record ReceiptFile(String filename, byte[] content) {
    }

    /**
     * @param username   usuario autenticado
     * @param canReadAll si puede leer pedidos ajenos (ORDER_READ_ALL)
     */
    @Transactional(readOnly = true)
    public ReceiptFile generate(UUID orderId, String username, boolean canReadAll) {
        OrderReceiptData data = collect(orderId, username, canReadAll);
        return new ReceiptFile("comprobante-" + data.orderNumber() + ".pdf", renderer.render(data));
    }

    private OrderReceiptData collect(UUID orderId, String username, boolean canReadAll) {
        // Pedido ajeno e inexistente responden igual (404): no se revela que existe.
        // La propiedad se comprueba antes que el estado, para no informar nada de un pedido ajeno.
        OrderEntity order = orderRepository.findByExternalId(orderId)
                .filter(found -> canReadAll || found.getUser().getEmail().equals(username))
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos el pedido: ", orderId));

        PaymentEntity payment = paymentRepository.findByOrder_ExternalId(orderId).orElse(null);

        if (order.getStatus() != OrderStatus.PAID
                || payment == null || payment.getPaymentStatus() != PaymentStatus.APPROVED) {
            throw new BusinessRuleException("El comprobante está disponible solo para compras confirmadas.");
        }

        UserEntity customer = order.getUser();
        String email = customer.getEmail();

        return new OrderReceiptData(
                order.getExternalId(),
                order.getCreatedAt(),
                // Una fecha recuperada de la creacion del pago es una estimacion: no se presenta como confirmacion.
                payment.getApprovedAtSource() == ApprovalDateSource.RECORDED ? payment.getApprovedAt() : null,
                (customer.getName() + " " + customer.getLastName()).trim(),
                // El correo de relleno de una cuenta anonimizada no es un dato del cliente.
                email.endsWith(UserPurgeService.ANONYMIZED_DOMAIN) ? null : email,
                methodLabel(payment.getPaymentMethod()),
                delivery(order),
                lines(order),
                order.getItemsOriginalTotal(),
                order.getPromotionsDiscountTotal(),
                payment.getAmount());
    }

    private static List<OrderReceiptData.Line> lines(OrderEntity order) {
        return order.getItems().stream()
                .sorted(Comparator.comparing(OrderItemEntity::getId))
                .map(OrderReceiptService::line)
                .toList();
    }

    private static OrderReceiptData.Line line(OrderItemEntity item) {
        boolean breakdown = item.hasPriceBreakdown();

        return new OrderReceiptData.Line(
                item.getProductNameSnapshot(),
                item.getVariantAttributeSnapshot(),
                item.getQuantity(),
                item.getOriginalUnitPrice(),
                breakdown ? null : item.getUnitPrice(),
                item.getDiscountAmount(),
                item.getSubtotal(),
                promotion(item));
    }

    /** Solo el detalle comercial ("2x1", "20% OFF"): el nombre de la promocion es interno. */
    private static String promotion(OrderItemEntity item) {
        if (item.getPriceSource() == null || item.getDiscountAmount() == null || item.getDiscountAmount().signum() <= 0) {
            return null;
        }

        return switch (item.getPriceSource()) {
            case PROMOTION -> item.getPromotionDetailSnapshot() == null
                    ? "Promoción" : "Promoción: " + item.getPromotionDetailSnapshot();
            case WHOLESALE -> "Precio mayorista";
            case RETAIL -> null;
        };
    }

    /** La entrega sale de la copia del pedido; la direccion actual del cliente no se consulta. */
    private static OrderReceiptData.Delivery delivery(OrderEntity order) {
        if (order.getDeliveryType() != DeliveryType.DELIVERY) {
            return new OrderReceiptData.Delivery(false, null);
        }

        if (isBlank(order.getDeliveryStreet())) {
            return new OrderReceiptData.Delivery(true, null);
        }

        StringBuilder address = new StringBuilder(order.getDeliveryStreet().trim());
        append(address, " ", order.getDeliveryStreetNumber());
        append(address, ", piso ", order.getDeliveryFloor());
        append(address, ", depto. ", order.getDeliveryApartmentNumber());
        append(address, ", ", order.getDeliveryCity());
        append(address, ", ", order.getDeliveryProvince());
        append(address, " (CP ", order.getDeliveryZipCode());
        if (!isBlank(order.getDeliveryZipCode())) {
            address.append(')');
        }

        return new OrderReceiptData.Delivery(true, address.toString());
    }

    private static void append(StringBuilder text, String separator, String part) {
        if (!isBlank(part)) {
            text.append(separator).append(part.trim());
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static String methodLabel(PaymentMethod method) {
        return switch (method) {
            case TRANSFER -> "Transferencia bancaria";
            case MERCADO_PAGO -> "Mercado Pago";
            case CREDIT_CARD -> "Tarjeta de crédito";
            case DEBIT_CARD -> "Tarjeta de débito";
            case CASH -> "Efectivo";
        };
    }
}
