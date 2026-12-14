package com.utn.vinoteca.features.geocoding.provider;

import java.math.BigDecimal;
import java.util.List;

/**
 * Proveedor externo de geocodificacion. Cambiar de proveedor es escribir otra implementacion. Las implementaciones no
 * registran en logs claves, textos buscados ni coordenadas, y fallan solo con {@link GeocodingUnavailableException}.
 */
public interface GeocodingProvider {

    /** Resultados para un texto, como los ordena el proveedor. Lista vacia si no hay. */
    List<GeocodedPlace> search(String text, int limit);

    /** Sugerencias para un texto a medio escribir. Lista vacia si no hay. */
    List<GeocodedPlace> autocomplete(AutocompleteQuery query);

    /** Direccion de un punto. Lista vacia si no hay. */
    List<GeocodedPlace> reverse(BigDecimal latitude, BigDecimal longitude);

    /** Texto de atribucion que exige el proveedor, para mostrar junto a los resultados. */
    String attribution();
}
