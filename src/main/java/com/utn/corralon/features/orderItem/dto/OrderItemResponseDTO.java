package com.utn.corralon.features.orderItem.dto;

import lombok.*;

import java.math.BigDecimal;
import java.util.UUID;

@Setter
@Getter
@AllArgsConstructor
@RequiredArgsConstructor
@Builder
public class OrderItemResponseDTO {
    private UUID externalId;

    private UUID orderExternalId;

    private UUID productVariantExternalId;

    // Nombre del producto y de la variante al momento de la compra: el
    // historial no cambia si despues se renombran o se desactivan.
    private String productName;
    private String variantAttribute;

    private Integer quantity;

    private BigDecimal unitPrice;

    private BigDecimal subtotal;

}
