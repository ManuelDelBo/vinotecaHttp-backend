package com.utn.vinoteca.features.stockMovement.dto;

import com.utn.vinoteca.features.productVariant.dto.ProductVariantRequestDTO;
import com.utn.vinoteca.validation.StrictIntegerDeserializer;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Recepcion de una compra. El costo unitario incluye IVA. */
public record StockReceiptRequestDTO(
        @NotNull(message = "La variante es obligatoria.")
        UUID variantId,
        @JsonDeserialize(using = StrictIntegerDeserializer.class)
        @NotNull(message = "La cantidad es obligatoria.")
        @Min(value = 1, message = "La cantidad debe ser mayor que cero.")
        @Max(value = ProductVariantRequestDTO.MAX_UNITS, message = "La cantidad está fuera de rango.")
        Integer quantity,
        @NotNull(message = "El costo unitario es obligatorio.")
        @Positive(message = "El costo unitario debe ser mayor que cero.")
        @Digits(integer = 8, fraction = 2, message = "El costo admite hasta 8 enteros y 2 decimales.")
        BigDecimal unitCost,
        UUID supplierId,
        @NotNull(message = "La fecha de ingreso es obligatoria.")
        LocalDate receivedOn,
        @Size(max = 500, message = "La observación admite hasta 500 caracteres.")
        String note) {
}
