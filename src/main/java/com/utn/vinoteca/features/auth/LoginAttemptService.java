package com.utn.vinoteca.features.auth;

import com.utn.vinoteca.exception.TooManyLoginAttemptsException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Limite de intentos de inicio de sesion.
 *
 * Regla: tras {@code maxAttempts} intentos fallidos seguidos, los siguientes
 * se rechazan durante {@code lockDuration}. Un ingreso correcto reinicia la
 * cuenta.
 *
 * Decisiones de seguridad:
 *
 * - La clave es usuario + direccion del cliente. Si fuera solo el usuario,
 *   cualquiera podria bloquear la cuenta de un tercero equivocando su
 *   contrasena a proposito. Asi, el bloqueo afecta solo a quien fallo desde
 *   esa direccion.
 *
 * - El intento se cuenta ANTES de verificar la contrasena, en una operacion
 *   atomica por clave. Si se contara recien al fallar, una rafaga de pedidos
 *   simultaneos podria probar muchas contrasenas antes de que alguno llegara
 *   a registrar su fallo.
 *
 * - Se cuentan igual los usuarios que no existen, para no revelar cuales
 *   existen.
 *
 * - Mientras dura el bloqueo, nuevos intentos no lo extienden.
 *
 * El estado vive en memoria: se pierde al reiniciar la aplicacion y no se
 * comparte entre instancias.
 */
@Service
public class LoginAttemptService {

    // Tope de claves en memoria, para que una rafaga de usuarios inventados
    // no haga crecer el mapa sin limite.
    static final int MAX_TRACKED_KEYS = 50_000;
    private static final int PURGE_THRESHOLD = 1_000;

    private final int maxAttempts;
    private final Duration lockDuration;
    private final Clock clock;

    private final ConcurrentMap<String, Attempts> attemptsByKey = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptService(
            @Value("${app.security.login.max-attempts:5}") int maxAttempts,
            @Value("${app.security.login.lock-minutes:15}") long lockMinutes) {
        this(maxAttempts, Duration.ofMinutes(lockMinutes), Clock.systemUTC());
    }

    LoginAttemptService(int maxAttempts, Duration lockDuration, Clock clock) {
        this.maxAttempts = maxAttempts;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    public String keyFor(String username, String clientAddress) {
        String normalizedUsername = username == null
                ? ""
                : username.trim().toLowerCase(Locale.ROOT);

        return normalizedUsername + "|" + (clientAddress == null ? "" : clientAddress);
    }

    /**
     * Reserva un intento para la clave. Debe llamarse antes de verificar la
     * contrasena.
     *
     * @throws TooManyLoginAttemptsException si la clave esta bloqueada
     */
    public void registerAttempt(String key) {
        Instant now = clock.instant();
        purgeExpiredIfNeeded(now);

        // Sin lugar para claves nuevas: no se registra (no se bloquea a nadie
        // por un limite interno de memoria).
        if (attemptsByKey.size() >= MAX_TRACKED_KEYS && !attemptsByKey.containsKey(key)) {
            return;
        }

        // compute es atomico por clave: dos pedidos simultaneos no pueden
        // leer el mismo contador y avanzar ambos.
        Attempts result = attemptsByKey.compute(key, (ignored, current) -> {
            if (current == null || current.isExpired(now, lockDuration)) {
                return Attempts.first(now);
            }

            if (current.lockedUntil() != null) {
                return current;
            }

            if (current.count() >= maxAttempts) {
                return current.locked(now.plus(lockDuration));
            }

            return current.next(now);
        });

        if (result.lockedUntil() != null) {
            throw new TooManyLoginAttemptsException(secondsUntil(result.lockedUntil(), now));
        }
    }

    /** El intento reservado termino en credenciales invalidas. */
    public void registerFailure(String key) {
        Instant now = clock.instant();

        attemptsByKey.computeIfPresent(key, (ignored, current) ->
                current.lockedUntil() == null && current.count() >= maxAttempts
                        ? current.locked(now.plus(lockDuration))
                        : current);
    }

    /** Ingreso correcto: se olvida el historial de la clave. */
    public void registerSuccess(String key) {
        attemptsByKey.remove(key);
    }

    int trackedKeys() {
        return attemptsByKey.size();
    }

    private void purgeExpiredIfNeeded(Instant now) {
        if (attemptsByKey.size() > PURGE_THRESHOLD) {
            attemptsByKey.entrySet().removeIf(entry -> entry.getValue().isExpired(now, lockDuration));
        }
    }

    private static long secondsUntil(Instant lockedUntil, Instant now) {
        return Math.max(1, Duration.between(now, lockedUntil).toSeconds());
    }

    /**
     * @param count       intentos reservados desde el ultimo ingreso correcto
     * @param lastAttempt momento del ultimo intento contado
     * @param lockedUntil fin del bloqueo, o null si no esta bloqueada
     */
    private record Attempts(int count, Instant lastAttempt, Instant lockedUntil) {

        static Attempts first(Instant now) {
            return new Attempts(1, now, null);
        }

        Attempts next(Instant now) {
            return new Attempts(count + 1, now, null);
        }

        Attempts locked(Instant until) {
            return new Attempts(count, lastAttempt, until);
        }

        /** Vencio el bloqueo, o paso la ventana sin nuevos intentos. */
        boolean isExpired(Instant now, Duration window) {
            return lockedUntil != null
                    ? !now.isBefore(lockedUntil)
                    : !now.isBefore(lastAttempt.plus(window));
        }
    }
}
