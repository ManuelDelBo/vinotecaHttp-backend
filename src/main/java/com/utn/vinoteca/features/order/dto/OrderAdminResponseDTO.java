package com.utn.vinoteca.features.order.dto;

import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.orderItem.dto.OrderItemResponseDTO;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
public class OrderAdminResponseDTO {

    private UUID externalId;
    private UUID userExternalId;
    private String customerName;
    private UUID addressExternalId;
    private BigDecimal total;
    private BigDecimal itemsOriginalTotal;
    private BigDecimal promotionsDiscountTotal;
    private OrderStatus status;
    private LocalDateTime createdAt;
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

    // Cobro de Mercado Pago en revision, o null.
    private PaymentReviewState paymentReview;

}
