package com.utn.corralon.features.cost.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Un ingreso o ajuste de una variante.
 *
 * @param unitCost         costo unitario pagado o declarado; null en ajustes y en ingresos anteriores a los costos
 * @param averageCostAfter costo promedio despues del movimiento, si se conocia
 */
public record CostHistoryEntryDTO(Kind kind, LocalDateTime date, LocalDate receivedOn, int quantity, BigDecimal unitCost,
                                  BigDecimal averageCostAfter, String supplierName, String userName, String note) {

    public enum Kind {
        /** Compra recibida. */
        PURCHASE,
        /** Stock con el que se creo la variante. */
        INITIAL_STOCK,
        /** Ingreso registrado antes de que existieran los costos. */
        UNCOSTED_ENTRY,
        /** Correccion de inventario: no es una compra. */
        ADJUSTMENT
    }
}
