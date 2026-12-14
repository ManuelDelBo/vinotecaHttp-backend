package com.utn.vinoteca.features.geocoding.provider;

/**
 * Consulta de sugerencias, siempre limitada a Argentina.
 *
 * @param type          tipo de resultado pedido (por ejemplo street o city); null = cualquiera
 * @param latitude      punto cuya cercania se prioriza; null = ninguno
 * @param longitude     idem
 * @param radiusMeters  mayor que 0 = solo dentro de ese radio alrededor del punto; 0 = todo el pais
 */
public record AutocompleteQuery(String text, String type, Double latitude, Double longitude, int radiusMeters,
                                int limit) {

    // Contiene lo que busca la persona: que ningun log lo muestre por accidente.
    @Override
    public String toString() {
        return "AutocompleteQuery[type=" + type + ", radiusMeters=" + radiusMeters + "]";
    }
}
