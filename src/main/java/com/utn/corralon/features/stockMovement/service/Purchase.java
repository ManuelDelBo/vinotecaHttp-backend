package com.utn.corralon.features.stockMovement.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Datos de una recepcion de compra. {@code supplierId} es el id interno y puede ser null. */
public record Purchase(UUID variantId, Integer quantity, BigDecimal unitCost, Long supplierId, LocalDate receivedOn,
                       String note) {
}
