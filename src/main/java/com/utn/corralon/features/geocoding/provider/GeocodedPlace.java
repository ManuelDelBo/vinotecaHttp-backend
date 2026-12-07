package com.utn.corralon.features.geocoding.provider;

import java.math.BigDecimal;

/**
 * Lugar normalizado, independiente del proveedor. Los nombres coinciden con los de una direccion de la aplicacion. Todo
 * puede faltar salvo las coordenadas.
 *
 * @param precision que tan fino es el resultado (por ejemplo building, street, city)
 */
public record GeocodedPlace(String formatted, String street, String streetNumber, String city, String province,
                            String zipCode, String countryCode, BigDecimal latitude, BigDecimal longitude,
                            String precision) {

    // Contiene datos de domicilio: que ningun log los muestre por accidente.
    @Override
    public String toString() {
        return "GeocodedPlace[precision=" + precision + "]";
    }
}
