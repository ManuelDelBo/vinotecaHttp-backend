package com.utn.vinoteca.features.geocoding.provider.geoapify;

import com.utn.vinoteca.features.geocoding.config.GeocodingProperties;
import com.utn.vinoteca.features.geocoding.provider.AutocompleteQuery;
import com.utn.vinoteca.features.geocoding.provider.GeocodedPlace;
import com.utn.vinoteca.features.geocoding.provider.GeocodingProvider;
import com.utn.vinoteca.features.geocoding.provider.GeocodingUnavailableException;
import com.utn.vinoteca.features.geocoding.provider.GeocodingUnavailableException.Reason;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Geoapify (https://apidocs.geoapify.com): /v1/geocode/search, /v1/geocode/autocomplete y
 * /v1/geocode/reverse con format=json. La clave viaja en
 * el parametro apiKey, asi que NUNCA se registran URLs ni excepciones de este cliente.
 */
@Slf4j
@Component
public class GeoapifyGeocodingProvider implements GeocodingProvider {

    private static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final String ATTRIBUTION = "Powered by Geoapify · © OpenStreetMap contributors";

    private final GeocodingProperties properties;
    private final RestClient client;
    private final JsonMapper json = JsonMapper.builder().build();

    public GeoapifyGeocodingProvider(GeocodingProperties properties) {
        this.properties = properties;

        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                // Sin redirecciones: la clave no se reenvia a otro servidor.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());

        this.client = RestClient.builder().requestFactory(factory).baseUrl(properties.baseUrl()).build();
    }

    @Override
    public List<GeocodedPlace> search(String text, int limit) {
        String bias = "proximity:" + properties.biasLongitude() + "," + properties.biasLatitude() + "|countrycode:ar";

        return call("/v1/geocode/search?text={text}&limit={limit}&bias={bias}&lang=es&format=json&apiKey={key}",
                Map.of("text", text, "limit", limit, "bias", bias, "key", properties.apiKey()));
    }

    @Override
    public List<GeocodedPlace> autocomplete(AutocompleteQuery query) {
        // Para pedir calles se usa la busqueda comun: el autocompletado solo compara el comienzo del nombre y con
        // "Guemes" no encuentra "Martin Miguel de Guemes".
        String path = "street".equals(query.type()) ? "/v1/geocode/search" : "/v1/geocode/autocomplete";
        StringBuilder template = new StringBuilder(path).append("?text={text}&limit={limit}&filter={filter}");
        Map<String, Object> values = new HashMap<>();
        values.put("text", query.text());
        values.put("limit", query.limit());
        values.put("filter", "countrycode:ar");
        values.put("key", properties.apiKey());

        if (query.latitude() != null && query.longitude() != null) {
            String point = query.longitude() + "," + query.latitude();
            template.append("&bias={bias}");
            values.put("bias", "proximity:" + point);
            if (query.radiusMeters() > 0) {
                values.put("filter", "circle:" + point + "," + query.radiusMeters());
            }
        }
        if (query.type() != null) {
            template.append("&type={type}");
            values.put("type", query.type());
        }

        return call(template.append("&lang=es&format=json&apiKey={key}").toString(), values);
    }

    @Override
    public List<GeocodedPlace> reverse(BigDecimal latitude, BigDecimal longitude) {
        return call("/v1/geocode/reverse?lat={lat}&lon={lon}&limit=1&lang=es&format=json&apiKey={key}",
                Map.of("lat", latitude.toPlainString(), "lon", longitude.toPlainString(), "key", properties.apiKey()));
    }

    @Override
    public String attribution() {
        return ATTRIBUTION;
    }

    private List<GeocodedPlace> call(String template, Map<String, ?> values) {
        if (!properties.hasApiKey()) {
            throw new GeocodingUnavailableException(Reason.NOT_CONFIGURED);
        }

        Reply reply;
        try {
            reply = client.get().uri(template, values).exchange((request, response) -> new Reply(
                    response.getStatusCode().value(), response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1)));
        } catch (RuntimeException ex) {
            throw failure(isTimeout(ex) ? Reason.TIMEOUT : Reason.CONNECTION, 0);
        }

        if (reply.status() == 401 || reply.status() == 403) {
            throw failure(Reason.REJECTED_KEY, reply.status());
        }
        if (reply.status() == 429) {
            throw failure(Reason.QUOTA_EXCEEDED, reply.status());
        }
        if (reply.status() != 200 || reply.body().length > MAX_RESPONSE_BYTES) {
            throw failure(Reason.BAD_RESPONSE, reply.status());
        }

        return parse(reply.body());
    }

    private List<GeocodedPlace> parse(byte[] body) {
        JsonNode results;
        try {
            results = json.readTree(body).get("results");
        } catch (RuntimeException ex) {
            throw failure(Reason.BAD_RESPONSE, 200);
        }

        if (results == null || !results.isArray()) {
            throw failure(Reason.BAD_RESPONSE, 200);
        }

        List<GeocodedPlace> places = new ArrayList<>();

        for (JsonNode result : results) {
            BigDecimal latitude = coordinate(result.get("lat"), 90);
            BigDecimal longitude = coordinate(result.get("lon"), 180);

            // Sin un punto valido el resultado no sirve para ubicar nada.
            if (latitude == null || longitude == null) {
                continue;
            }

            String country = text(result, "country_code", 255);
            places.add(new GeocodedPlace(
                    text(result, "formatted", 500),
                    text(result, "street", 255),
                    text(result, "housenumber", 255),
                    text(result, "city", 255),
                    text(result, "state", 100),
                    text(result, "postcode", 255),
                    country != null && country.length() == 2 ? country.toUpperCase(Locale.ROOT) : null,
                    latitude,
                    longitude,
                    text(result, "result_type", 50)));
        }

        return places;
    }

    private static BigDecimal coordinate(JsonNode node, int limit) {
        if (node == null || !node.isNumber()) {
            return null;
        }

        double value = node.doubleValue();
        if (!Double.isFinite(value) || Math.abs(value) > limit) {
            return null;
        }

        return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
    }

    private static String text(JsonNode result, String field, int maxLength) {
        JsonNode node = result.get(field);
        if (node == null || !node.isString()) {
            return null;
        }

        String value = node.stringValue().trim();
        if (value.isEmpty()) {
            return null;
        }

        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }

    private static boolean isTimeout(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException
                    || cause instanceof java.util.concurrent.TimeoutException) {
                return true;
            }
        }
        return false;
    }

    /** Solo el motivo y el codigo HTTP: nunca la URL, el cuerpo ni la excepcion original. */
    private static GeocodingUnavailableException failure(Reason reason, int status) {
        log.warn("Geocodificacion no disponible: motivo={} http={}", reason, status == 0 ? "-" : status);
        return new GeocodingUnavailableException(reason);
    }

    private record Reply(int status, byte[] body) {
    }
}
