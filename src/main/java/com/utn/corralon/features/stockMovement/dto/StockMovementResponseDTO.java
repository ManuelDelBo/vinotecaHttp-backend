package com.utn.corralon.features.stockMovement.dto;

import com.utn.corralon.features.stockMovement.enums.StockMovementType;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * @param quantity        cantidad tal como se registro (positiva en ingresos,
 *                        ventas y devoluciones; con signo en ajustes)
 * @param signedQuantity  efecto real sobre el stock: negativo si lo redujo
 * @param resultingStock  stock de la variante despues del movimiento (null
 *                        en movimientos anteriores a ese registro)
 * @param orderExternalId pedido que origino el movimiento, si corresponde
 */
public record StockMovementResponseDTO(
    UUID externalId,
    StockMovementType type,
    Integer quantity,
    LocalDateTime movementDate,
    String reason,
    UUID variantExternalId,
    Integer signedQuantity,
    Integer resultingStock,
    UUID orderExternalId
) {}
