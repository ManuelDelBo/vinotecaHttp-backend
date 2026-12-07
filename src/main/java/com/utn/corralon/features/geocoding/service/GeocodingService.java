package com.utn.corralon.features.geocoding.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.features.geocoding.config.GeocodingProperties;
import com.utn.corralon.features.geocoding.dto.GeocodingResponseDTO;
import com.utn.corralon.features.geocoding.dto.GeocodingResultDTO;
import com.utn.corralon.features.geocoding.provider.GeocodedPlace;
import com.utn.corralon.features.geocoding.provider.GeocodingProvider;
import com.utn.corralon.features.geocoding.provider.GeocodingUnavailableException;
import com.utn.corralon.features.geocoding.provider.GeocodingUnavailableException.Reason;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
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

    public GeocodingResponseDTO search(String user, String text, Integer limit) {
        String query = text == null ? "" : text.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();

        if (query.length() < MIN_TEXT || query.length() > MAX_TEXT) {
            throw new BadRequestException("La búsqueda debe tener entre " + MIN_TEXT + " y " + MAX_TEXT + " caracteres.");
        }

        int max = limit == null ? DEFAULT_LIMIT : limit;
        if (max < 1 || max > MAX_LIMIT) {
            throw new BadRequestException("El límite debe estar entre 1 y " + MAX_LIMIT + ".");
        }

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
