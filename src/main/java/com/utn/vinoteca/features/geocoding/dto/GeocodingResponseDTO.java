package com.utn.vinoteca.features.geocoding.dto;

import java.util.List;

/** @param attribution texto que hay que mostrar junto a los resultados */
public record GeocodingResponseDTO(List<GeocodingResultDTO> results, String attribution) {
}
