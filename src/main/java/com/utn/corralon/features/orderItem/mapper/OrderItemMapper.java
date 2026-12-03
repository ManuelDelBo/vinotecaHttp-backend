package com.utn.corralon.features.orderItem.mapper;


import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.orderItem.dto.OrderItemRequestDTO;
import com.utn.corralon.features.orderItem.dto.OrderItemResponseDTO;
import com.utn.corralon.features.orderItem.entity.OrderItemEntity;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@RequiredArgsConstructor
@Component

public class OrderItemMapper {
    private final ModelMapper modelMapper;

    public OrderItemResponseDTO toResponseDTO(OrderItemEntity entity) {

        OrderItemResponseDTO dto =
                modelMapper.map(entity, OrderItemResponseDTO.class);

        dto.setOrderExternalId(
                entity.getOrder().getExternalId()
        );

        dto.setProductVariantExternalId(
                entity.getProductVariant().getExternalId()
        );

        // Se usa la copia guardada en el pedido. Los pedidos anteriores a esa
        // copia toman el nombre actual de la variante.
        dto.setProductName(entity.getProductNameSnapshot() != null
                ? entity.getProductNameSnapshot()
                : entity.getProductVariant().getProduct().getName());
        dto.setVariantAttribute(entity.getVariantAttributeSnapshot() != null
                ? entity.getVariantAttributeSnapshot()
                : entity.getProductVariant().getAttribute());

        // Desglose guardado en el pedido (null en pedidos historicos). Nada se recalcula: todo sale de lo guardado.
        if (entity.hasPriceBreakdown()) {
            dto.setOriginalUnitPrice(entity.getOriginalUnitPrice());
            dto.setOriginalTotal(entity.getOriginalUnitPrice().multiply(BigDecimal.valueOf(entity.getQuantity())));
            dto.setDiscountAmount(entity.getDiscountAmount());
            dto.setPriceSource(entity.getPriceSource());
            dto.setPromotionName(entity.getPromotionNameSnapshot());
            dto.setPromotionDetail(entity.getPromotionDetailSnapshot());
        }

        return dto;
    }

    public OrderItemEntity toEntity(
            OrderEntity order,
            ProductVariantEntity variant,
            Integer quantity,
            BigDecimal unitPrice,
            BigDecimal subtotal
    ) {

        return OrderItemEntity.builder()
                .order(order)
                .productVariant(variant)
                .quantity(quantity)
                .unitPrice(unitPrice)
                .subtotal(subtotal)
                .build();
    }
}

