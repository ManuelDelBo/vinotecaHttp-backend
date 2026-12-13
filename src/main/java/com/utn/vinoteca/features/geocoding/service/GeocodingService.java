package com.utn.vinoteca.features.geocoding.service;

import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.features.geocoding.config.GeocodingProperties;
import com.utn.vinoteca.features.geocoding.dto.GeocodingResponseDTO;
import com.utn.vinoteca.features.geocoding.dto.GeocodingResultDTO;
import com.utn.vinoteca.features.geocoding.provider.AutocompleteQuery;
import com.utn.vinoteca.features.geocoding.provider.GeocodedPlace;
import com.utn.vinoteca.features.geocoding.provider.GeocodingProvider;
import com.utn.vinoteca.features.geocoding.provider.GeocodingUnavailableException;
import com.utn.vinoteca.features.geocoding.provider.GeocodingUnavailableException.Reason;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.function.Supplier;

/**
 * Busqueda de direcciones y direccion de un punto. Valida, limita, reutiliza respuestas recientes y ordena primero lo de
 * Argentina y Mar del Plata. No guarda nada en la base y no registra lo que se busca.
 */
@Service
public class GeocodingService {

    static final int MIN_TEXT = 3;
    static final int MAX_TEXT = 200;
    static final int DEFAULT_LIMIT = 5;
    static final int MAX_LIMIT = 8;
    /** Tras un "limite alcanzado" del proveedor no se lo vuelve a llamar durante este tiempo. */
    static final Duration QUOTA_PAUSE = Duration.ofSeconds(60);
    private static final int MAX_COORDINATE_SCALE = 30;
    static final int LOCAL_RADIUS_METERS = 25_000;
    static final int LOCALITY_RADIUS_METERS = 15_000;
    /** Se piden de mas porque el proveedor repite una calle por cada tramo. */
    static final int PROVIDER_LIMIT = 10;
    /** Un numero despues de la calle ("Colon 1000"); no cuenta el del nombre ("9 de Julio"). */
    private static final Pattern HOUSE_NUMBER = Pattern.compile("\\S\\s+\\d{1,6}[a-zA-Z]?(?=\\s|$)");

    private final GeocodingProvider provider;
    private final GeocodingProperties properties;
    private final GeocodingCache cache;
    private final GeocodingRateLimiter limiter;
    private final Clock clock;
    private volatile Instant pausedUntil = Instant.MIN;

    @Autowired
    public GeocodingService(GeocodingProvider provider, GeocodingProperties properties) {
        this(provider, properties, Clock.systemUTC());
    }

    GeocodingService(GeocodingProvider provider, GeocodingProperties properties, Clock clock) {
        this.provider = provider;
        this.properties = properties;
        this.clock = clock;
        this.cache = new GeocodingCache(properties.cacheTtl(), properties.cacheMaxEntries(), clock);
        this.limiter = new GeocodingRateLimiter(properties.requestsPerMinutePerUser(), properties.requestsPerSecond(),
                properties.requestsPerDay(), clock);
    }

    /**
     * Sugerencias mientras se escribe, solo de Argentina. Sin localidad: primero alrededor de Mar del Plata y, si no hay
     * nada, en todo el pais. Con localidad despues de una coma ("Colon, Balcarce"): solo en la zona de esa localidad.
     */
    public GeocodingResponseDTO autocomplete(String user, String text, Integer limit) {
        String query = text(text);
        int max = limit(limit);

        limiter.checkUser(user);

        int comma = query.indexOf(',');
        String street = comma < 0 ? query : query.substring(0, comma).trim();
        String locality = comma < 0 ? "" : query.substring(comma + 1).trim();
        // "Colon, 1000" o una localidad a medio escribir no cambian la zona.
        if (locality.length() < MIN_TEXT || locality.chars().noneMatch(Character::isLetter)) {
            street = query.replace(",", " ").replaceAll("\\s+", " ").trim();
            locality = "";
        }

        List<GeocodedPlace> places;
        if (locality.isEmpty() || fold(locality).startsWith(fold(properties.biasCity()))) {
            places = around(street, properties.biasLatitude(), properties.biasLongitude(), LOCAL_RADIUS_METERS)
                    .stream().sorted(priority()).toList();
            if (places.isEmpty() && locality.isEmpty()) {
                places = suggest(new AutocompleteQuery(street, null, null, null, 0, PROVIDER_LIMIT));
            }
        } else {
            List<GeocodedPlace> found = suggest(new AutocompleteQuery(locality, "city", properties.biasLatitude(),
                    properties.biasLongitude(), 0, 1));
            if (found.isEmpty()) {
                places = suggest(new AutocompleteQuery(query, null, null, null, 0, PROVIDER_LIMIT));
            } else {
                places = around(street, found.get(0).latitude().doubleValue(), found.get(0).longitude().doubleValue(),
                        LOCALITY_RADIUS_METERS);
            }
        }

        return respond(distinct(places).stream().limit(max).toList());
    }

    /**
     * Sugerencias dentro de un radio. El proveedor, ante un nombre completo sin altura ("Colon"), puede devolver solo
     * lugares y ninguna calle: en ese caso se piden ademas las calles. Pedir siempre solo calles estropearia los nombres
     * a medio escribir ("Colo").
     */
    private List<GeocodedPlace> around(String text, double latitude, double longitude, int radius) {
        List<GeocodedPlace> any = suggest(
                new AutocompleteQuery(text, null, latitude, longitude, radius, PROVIDER_LIMIT));

        if (any.isEmpty() || HOUSE_NUMBER.matcher(text).find()
                || any.stream().anyMatch(place -> "street".equals(place.precision()) || "building".equals(place.precision()))) {
            return any;
        }

        List<GeocodedPlace> places = new ArrayList<>(suggest(
                new AutocompleteQuery(text, "street", latitude, longitude, radius, PROVIDER_LIMIT)));
        places.addAll(any);
        return places;
    }

    private List<GeocodedPlace> suggest(AutocompleteQuery query) {
        String key = String.join("|", "a", query.type(), String.valueOf(query.latitude()),
                String.valueOf(query.longitude()), String.valueOf(query.radiusMeters()), String.valueOf(query.limit()),
                query.text().toLowerCase(Locale.ROOT));

        return resolve(key, () -> provider.autocomplete(query));
    }

    private static List<GeocodedPlace> distinct(List<GeocodedPlace> places) {
        Map<String, GeocodedPlace> unique = new LinkedHashMap<>();
        places.forEach(place -> unique.putIfAbsent(
                place.formatted() != null ? place.formatted() : place.latitude() + "," + place.longitude(), place));
        return List.copyOf(unique.values());
    }

    private static String text(String text) {
        String query = text == null ? "" : text.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();

        if (query.length() < MIN_TEXT || query.length() > MAX_TEXT) {
            throw new BadRequestException("La búsqueda debe tener entre " + MIN_TEXT + " y " + MAX_TEXT + " caracteres.");
        }

        return query;
    }

    private static int limit(Integer limit) {
        int max = limit == null ? DEFAULT_LIMIT : limit;
        if (max < 1 || max > MAX_LIMIT) {
            throw new BadRequestException("El límite debe estar entre 1 y " + MAX_LIMIT + ".");
        }

        return max;
    }

    public GeocodingResponseDTO search(String user, String text, Integer limit) {
        String query = text(text);
        int max = limit(limit);

        limiter.checkUser(user);

        return respond(resolve("s|" + max + "|" + query.toLowerCase(Locale.ROOT), () -> provider.search(query, max))
                .stream().sorted(priority()).limit(max).toList());
    }

    public GeocodingResponseDTO reverse(String user, BigDecimal latitude, BigDecimal longitude) {
        BigDecimal lat = coordinate(latitude, 90, "latitud");
        BigDecimal lon = coordinate(longitude, 180, "longitud");

        limiter.checkUser(user);

        return respond(resolve("r|" + lat.toPlainString() + "|" + lon.toPlainString(), () -> provider.reverse(lat, lon))
                .stream().limit(1).toList());
    }

    private List<GeocodedPlace> resolve(String key, Supplier<List<GeocodedPlace>> call) {
        return cache.get(key).orElseGet(() -> {
            if (clock.instant().isBefore(pausedUntil)) {
                throw new GeocodingUnavailableException(Reason.QUOTA_EXCEEDED);
            }

            limiter.checkProviderCall();

            try {
                List<GeocodedPlace> places = call.get();
                cache.put(key, places);
                return places;
            } catch (GeocodingUnavailableException ex) {
                if (ex.getReason() == Reason.QUOTA_EXCEEDED) {
                    pausedUntil = clock.instant().plus(QUOTA_PAUSE);
                }
                throw ex;
            }
        });
    }

    /** Orden estable: Mar del Plata, despues el resto de Argentina y por ultimo lo demas. */
    private Comparator<GeocodedPlace> priority() {
        String city = fold(properties.biasCity());

        return Comparator.comparingInt(place -> {
            if (!"AR".equals(place.countryCode())) {
                return 2;
            }
            return fold(place.city()).equals(city) ? 0 : 1;
        });
    }

    private static String fold(String value) {
        return value == null ? ""
                : Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).trim();
    }

    private static BigDecimal coordinate(BigDecimal value, int limit, String name) {
        // La escala se controla antes de redondear: un exponente enorme haria costosisimo (o imposible) el calculo.
        if (value == null || value.abs().compareTo(BigDecimal.valueOf(limit)) > 0
                || value.scale() > MAX_COORDINATE_SCALE || value.scale() < -MAX_COORDINATE_SCALE) {
            throw new BadRequestException("La " + name + " debe estar entre -" + limit + " y " + limit + ".");
        }

        return value.setScale(6, RoundingMode.HALF_UP);
    }

    private GeocodingResponseDTO respond(List<GeocodedPlace> places) {
        return new GeocodingResponseDTO(places.stream().map(GeocodingResultDTO::of).toList(), provider.attribution());
    }
}
