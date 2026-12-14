package com.utn.vinoteca.features.geocoding.service;

import com.utn.vinoteca.exception.TooManyRequestsException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/**
 * Limites en memoria (se reinician con la aplicacion y no se comparten entre instancias): por usuario, para que nadie
 * acapare el servicio, y globales por segundo y por dia, para no pasar el plan del proveedor.
 */
final class GeocodingRateLimiter {

    private static final int PURGE_THRESHOLD = 1_000;

    private final int perUserPerMinute;
    private final int perSecond;
    private final int perDay;
    private final Clock clock;
    private final Map<String, Deque<Instant>> users = new HashMap<>();
    private final Deque<Instant> lastSecond = new ArrayDeque<>();
    private final Deque<Instant> lastDay = new ArrayDeque<>();

    GeocodingRateLimiter(int perUserPerMinute, int perSecond, int perDay, Clock clock) {
        this.perUserPerMinute = perUserPerMinute;
        this.perSecond = perSecond;
        this.perDay = perDay;
        this.clock = clock;
    }

    /** Cuenta un pedido del usuario (tambien los que se resuelven desde la memoria). */
    synchronized void checkUser(String user) {
        Instant now = clock.instant();

        if (users.size() > PURGE_THRESHOLD) {
            users.values().removeIf(history -> {
                drop(history, now, Duration.ofMinutes(1));
                return history.isEmpty();
            });
        }

        take(users.computeIfAbsent(user, key -> new ArrayDeque<>()), now, Duration.ofMinutes(1), perUserPerMinute,
                "Hiciste muchas búsquedas seguidas. Esperá un momento.");
    }

    /** Reserva una llamada al proveedor. */
    synchronized void checkProviderCall() {
        Instant now = clock.instant();
        drop(lastDay, now, Duration.ofDays(1));
        drop(lastSecond, now, Duration.ofSeconds(1));

        if (lastDay.size() >= perDay) {
            throw tooMany("Se alcanzó el límite diario de búsquedas. Cargá la dirección a mano.",
                    Duration.between(now, lastDay.peekFirst().plus(Duration.ofDays(1))));
        }

        take(lastSecond, now, Duration.ofSeconds(1), perSecond, "Hay muchas búsquedas en este momento. Probá de nuevo.");
        lastDay.addLast(now);
    }

    private static void take(Deque<Instant> history, Instant now, Duration window, int max, String message) {
        drop(history, now, window);

        if (history.size() >= max) {
            throw tooMany(message, Duration.between(now, history.peekFirst().plus(window)));
        }

        history.addLast(now);
    }

    private static void drop(Deque<Instant> history, Instant now, Duration window) {
        Instant cutoff = now.minus(window);
        while (!history.isEmpty() && !history.peekFirst().isAfter(cutoff)) {
            history.pollFirst();
        }
    }

    private static TooManyRequestsException tooMany(String message, Duration wait) {
        return new TooManyRequestsException(message, (wait.toMillis() + 999) / 1000);
    }
}
