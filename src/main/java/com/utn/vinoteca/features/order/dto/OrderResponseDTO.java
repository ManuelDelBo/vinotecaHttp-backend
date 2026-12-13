package com.utn.vinoteca.features.order.dto;

import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.orderItem.dto.OrderItemResponseDTO;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder

public class OrderResponseDTO {
    private UUID externalId;

    private UUID userExternalId;

    private UUID addressExternalId;

    private BigDecimal total;
    // Desglose (pedidos posteriores a la V6): suma de precio de lista x cantidad y descuentos. En historicos: null.
    private BigDecimal itemsOriginalTotal;
    private BigDecimal promotionsDiscountTotal;

    private LocalDateTime createdAt;

    private OrderStatus status;

    private DeliveryType deliveryType;

    private List<OrderItemResponseDTO> items;

    // Vencimiento del plazo de pago y datos de la cancelacion, si hubo.
    private LocalDateTime expiresAt;
    private String cancellationReason;
    private LocalDateTime cancelledAt;

    // Direccion de entrega tal como era al confirmar el pedido. No depende de
    // que el cliente conserve esa direccion en su perfil.
    private String deliveryStreet;
    private String deliveryStreetNumber;
    private String deliveryFloor;
    private String deliveryApartmentNumber;
    private String deliveryCity;
    private String deliveryZipCode;
    private String deliveryProvince;
    private String deliveryCountryCode;
    private BigDecimal deliveryLatitude;
    private BigDecimal deliveryLongitude;

    // Cobro de Mercado Pago en revision, o null. Mientras este, la cancelacion no es definitiva ni se paga de nuevo.
    private PaymentReviewState paymentReview;

}
