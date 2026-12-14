package com.utn.vinoteca.features.stockSettings;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record StockSettingsRequestDTO(
        @NotNull(message = "El stock minimo es obligatorio.")
        @Min(value = 0, message = "El stock minimo no puede ser negativo.")
        @Max(value = 100000, message = "El stock minimo no puede superar 100000.")
        Integer lowStockThreshold) {
}
