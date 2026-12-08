package com.utn.corralon.features.cost.dto;

import com.utn.corralon.features.cost.CostSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Costo de una variante. SOLO para administracion.
 *
 * @param averageCost   costo promedio con IVA, o null si todavia es desconocido
 * @param initialCost   primer costo conocido de la variante (no cambia con las compras), o null
 * @param initialCostSource ESTIMATED_INITIAL_COST (65 % asignado por la V11) o DECLARED (informado al crear)
 */
public record VariantCostDTO(UUID variantId, UUID productId, String productName, String attribute, boolean active, int stock,
                             BigDecimal listPrice, BigDecimal averageCost, CostSource costSource,
                             BigDecimal initialCost, CostSource initialCostSource,
                             LocalDateTime initializedAt,
                             UUID supplierId, String supplierName) {
}
