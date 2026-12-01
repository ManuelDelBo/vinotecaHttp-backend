package com.utn.corralon.features.orderItem.dto;

import com.utn.corralon.features.pricing.engine.PriceSource;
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

    // Precio unitario EFECTIVO (subtotal / cantidad): solo referencial y por compatibilidad. NO usar para mostrar
    // descuentos ni para recalcular el subtotal (con promociones X por Y puede diferir un centavo).
    private BigDecimal unitPrice;

    // Importe FINAL y autoritativo de la linea.
    private BigDecimal subtotal;

    // Desglose del precio (pedidos posteriores a la V6). En pedidos historicos todo viaja en null.
    private BigDecimal originalUnitPrice;
    private BigDecimal originalTotal;
    private BigDecimal discountAmount;
    private PriceSource priceSource;
    private String promotionName;
    private String promotionDetail;

}
