package com.utn.vinoteca.features.geocoding.service;

import com.utn.vinoteca.features.geocoding.provider.GeocodedPlace;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Respuestas recientes en memoria (las menos usadas salen primero). No se persiste ni se registra. */
final class GeocodingCache {

    private record Cached(List<GeocodedPlace> places, Instant expiresAt) {
    }

    private final Duration ttl;
    private final Clock clock;
    private final Map<String, Cached> entries;

    GeocodingCache(Duration ttl, int maxEntries, Clock clock) {
        this.ttl = ttl;
        this.clock = clock;
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
                return size() > maxEntries;
            }
        };
    }

    synchronized Optional<List<GeocodedPlace>> get(String key) {
        Cached entry = entries.get(key);

        if (entry == null) {
            return Optional.empty();
        }
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(key);
            return Optional.empty();
        }

        return Optional.of(entry.places());
    }

    synchronized void put(String key, List<GeocodedPlace> places) {
        if (!ttl.isZero()) {
            entries.put(key, new Cached(List.copyOf(places), clock.instant().plus(ttl)));
        }
    }
}
