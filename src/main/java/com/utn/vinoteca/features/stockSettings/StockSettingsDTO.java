package com.utn.vinoteca.features.stockSettings;

/** Stock minimo general: una variante activa con estas unidades o menos necesita reposicion. */
public record StockSettingsDTO(int lowStockThreshold) {
}
