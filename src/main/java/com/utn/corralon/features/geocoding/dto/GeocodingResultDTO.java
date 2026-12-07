package com.utn.corralon.features.geocoding.dto;

import com.utn.corralon.features.geocoding.provider.GeocodedPlace;

import java.math.BigDecimal;

/**
 * Resultado para el frontend. Los nombres coinciden con los de AddressRequestDTO. Puede faltar cualquier dato salvo las
 * coordenadas. Elegir un resultado NO confirma la ubicacion: eso lo hace el usuario al guardar la direccion.
 *
 * @param precision tipo de resultado del proveedor (building, street, city...)
 */
public record GeocodingResultDTO(String formatted, String street, String streetNumber, String city, String province,
                                 String zipCode, String countryCode, BigDecimal latitude, BigDecimal longitude,
                                 String precision) {

    public static GeocodingResultDTO of(GeocodedPlace place) {
        return new GeocodingResultDTO(place.formatted(), place.street(), place.streetNumber(), place.city(),
                place.province(), place.zipCode(), place.countryCode(), place.latitude(), place.longitude(),
                place.precision());
    }

    @Override
    public String toString() {
        return "GeocodingResultDTO[precision=" + precision + "]";
    }
}
