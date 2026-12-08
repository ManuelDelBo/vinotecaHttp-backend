package com.utn.corralon.features.stockMovement.dto;

import com.utn.corralon.features.cost.CostSource;

import java.math.BigDecimal;
import java.util.UUID;

/** Resultado de una recepcion. Incluye costos: solo para administracion. */
public record StockReceiptResultDTO(UUID variantId, int stock, int quantity, BigDecimal unitCost,
                                    BigDecimal previousAverageCost, BigDecimal averageCost, CostSource costSource) {
}
