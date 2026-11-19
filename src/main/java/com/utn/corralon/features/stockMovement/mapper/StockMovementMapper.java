package com.utn.corralon.features.stockMovement.mapper;

import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.stockMovement.dto.StockMovementResponseDTO;
import com.utn.corralon.features.stockMovement.entity.StockMovementEntity;
import com.utn.corralon.features.stockMovement.enums.StockMovementType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class StockMovementMapper {

    private final OrderRepository orderRepository;

    // Los movimientos se crean desde StockService.
    // Este mapper es solo para consulta.
    public StockMovementResponseDTO toResponse(StockMovementEntity entity) {
        return new StockMovementResponseDTO(
                entity.getExternalId(),
                entity.getType(),
                entity.getQuantity(),
                entity.getMovementDate(),
                entity.getReason(),
                entity.getVariant().getExternalId(),
                signedQuantity(entity),
                entity.getResultingStock(),
                orderExternalId(entity)
        );
    }

    /** Efecto del movimiento sobre el stock: una venta lo reduce. */
    private Integer signedQuantity(StockMovementEntity entity) {
        if (entity.getQuantity() == null) {
            return null;
        }

        return entity.getType() == StockMovementType.SALE
                ? -Math.abs(entity.getQuantity())
                : entity.getQuantity();
    }

    private UUID orderExternalId(StockMovementEntity entity) {
        if (entity.getOrderId() == null) {
            return null;
        }

        return orderRepository.findById(entity.getOrderId())
                .map(OrderEntity::getExternalId)
                .orElse(null);
    }
}
