package com.utn.vinoteca.features.geocoding.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Geocodificacion (prefijo app.geocoding). La clave solo vive en el backend (variable GEOAPIFY_API_KEY): nunca va a
 * Angular ni a los logs ({@link #toString()} no la muestra). Sin clave la aplicacion arranca igual y solo la busqueda de
 * direcciones queda no disponible.
 *
 * @param apiKey                    clave de Geoapify; vacia = servicio no configurado
 * @param baseUrl                   servidor del proveedor (no se lee de variables de entorno: recibe la clave)
 * @param connectTimeout            tiempo maximo para conectar
 * @param readTimeout               tiempo maximo de espera de la respuesta
 * @param cacheTtl                  cuanto se reutiliza una respuesta (solo en memoria)
 * @param cacheMaxEntries           maximo de respuestas en memoria
 * @param requestsPerMinutePerUser  pedidos por minuto de cada usuario
 * @param requestsPerSecond         llamadas al proveedor por segundo, entre todos
 * @param requestsPerDay            llamadas al proveedor en 24 horas, entre todos
 * @param biasLatitude              punto cuya cercania se prioriza (Mar del Plata)
 * @param biasLongitude             idem
 * @param biasCity                  ciudad que se ordena primero
 */
@ConfigurationProperties(prefix = "app.geocoding")
public record GeocodingProperties(String apiKey, String baseUrl, Duration connectTimeout, Duration readTimeout,
                                  Duration cacheTtl, Integer cacheMaxEntries, Integer requestsPerMinutePerUser,
                                  Integer requestsPerSecond, Integer requestsPerDay, Double biasLatitude,
                                  Double biasLongitude, String biasCity) {

    public GeocodingProperties {
        apiKey = apiKey == null ? "" : apiKey.trim();
        baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://api.geoapify.com" : baseUrl.trim().replaceAll("/+$", "");
        connectTimeout = positive(connectTimeout, Duration.ofSeconds(3));
        readTimeout = positive(readTimeout, Duration.ofSeconds(10));
        cacheTtl = cacheTtl == null || cacheTtl.isNegative() ? Duration.ofMinutes(10) : cacheTtl;
        cacheMaxEntries = positive(cacheMaxEntries, 500);
        requestsPerMinutePerUser = positive(requestsPerMinutePerUser, 30);
        requestsPerSecond = positive(requestsPerSecond, 5);
        requestsPerDay = positive(requestsPerDay, 2500);
        biasLatitude = biasLatitude == null ? -38.0023 : biasLatitude;
        biasLongitude = biasLongitude == null ? -57.5575 : biasLongitude;
        biasCity = biasCity == null || biasCity.isBlank() ? "Mar del Plata" : biasCity.trim();
    }

    private static Duration positive(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }

    private static int positive(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }

    public boolean hasApiKey() {
        return !apiKey.isEmpty();
    }

    @Override
    public String toString() {
        return "GeocodingProperties[baseUrl=" + baseUrl + ", apiKey=" + (hasApiKey() ? "***" : "(sin configurar)") + "]";
    }
}
