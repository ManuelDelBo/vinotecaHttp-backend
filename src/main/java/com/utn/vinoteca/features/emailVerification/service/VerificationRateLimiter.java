package com.utn.vinoteca.features.emailVerification.service;

import com.utn.vinoteca.exception.TooManyRequestsException;
import com.utn.vinoteca.features.emailVerification.config.EmailVerificationProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limites de la verificacion de correo, en memoria.
 *
 * - Reenvio: como minimo {@code resendInterval} entre dos pedidos de la misma
 *   clave (correo + IP) y como maximo {@code maxResendsPerHour} por hora. La
 *   clave sale solo de lo que envia el cliente, asi que el limite se aplica
 *   igual exista o no la cuenta (no revela que correos estan registrados).
 * - Verificacion: {@code maxVerifyAttemptsPerIp} intentos por IP en la ventana.
 *
 * El estado se pierde al reiniciar y no se comparte entre instancias; el tope
 * por cuenta que protege el buzon se guarda en la base (ver EmailVerificationService).
 */
@Component
public class VerificationRateLimiter {

    static final int MAX_TRACKED_KEYS = 50_000;
    private static final Duration HOUR = Duration.ofHours(1);

    private final EmailVerificationProperties properties;
    private final Clock clock;
    private final Map<String, Deque<Instant>> resends = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> verifications = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> registrationsByIp = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> resendsByIp = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> registrationsByEmail = new ConcurrentHashMap<>();
    private final Map<String, Deque<Instant>> recoveriesByAccount = new ConcurrentHashMap<>();

    @Autowired
    public VerificationRateLimiter(EmailVerificationProperties properties) {
        this(properties, Clock.systemUTC());
    }

    VerificationRateLimiter(EmailVerificationProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** Registra un pedido de reenvio o lanza 429 si no corresponde todavia. */
    public void checkResend(String key) {
        Instant now = clock.instant();
        purgeIfNeeded(resends, now.minus(HOUR));

        Deque<Instant> history = resends.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (history) {
            dropOlderThan(history, now.minus(HOUR));

            if (!history.isEmpty()) {
                Duration sinceLast = Duration.between(history.peekLast(), now);
                if (sinceLast.compareTo(properties.resendInterval()) < 0) {
                    long wait = properties.resendInterval().minus(sinceLast).toSeconds() + 1;
                    throw new TooManyRequestsException(
                            "Ya te enviamos un enlace hace instantes. Esperá " + wait
                                    + " segundo(s) para pedir otro.", wait);
                }
            }

            if (history.size() >= properties.maxResendsPerHour()) {
                long wait = Duration.between(now, history.peekFirst().plus(HOUR)).toSeconds() + 1;
                throw new TooManyRequestsException(
                        "Pediste demasiados enlaces. Probá de nuevo en " + minutes(wait) + " minuto(s).", wait);
            }

            history.addLast(now);
        }
    }

    /**
     * Registro publico: cada registro (o reemplazo de una cuenta pendiente) puede enviar un
     * correo a un tercero. Limita por IP (todos los correos juntos) y por direccion. Ambas
     * claves salen solo de lo que envia el cliente, asi que el resultado no depende de que
     * el correo exista y no revela nada.
     */
    public void checkRegistration(String clientAddress, String email) {
        checkPerIp(registrationsByIp, clientAddress, properties.maxRegistrationsPerIpPerHour(),
                "Se hicieron demasiados registros desde tu red.");
        // Por correo: solo tope por hora (sin espera minima), asi quien se equivoca y reintenta no queda bloqueado.
        checkPerIp(registrationsByEmail, email, properties.maxResendsPerHour(),
                "Hubo demasiados registros con ese correo.");
    }

    /**
     * Recuperacion de contrasena: tope de pedidos por hora por CUENTA DE DESTINO, vengan de la IP que
     * vengan (evita inundar la casilla de una persona). La clave sale solo de lo que envia el cliente,
     * asi que el limite se aplica igual exista o no la cuenta y no revela nada.
     */
    public void checkAccountRecovery(String email, int maxPerHour) {
        checkPerIp(recoveriesByAccount, email, maxPerHour,
                "Ya se pidieron demasiados enlaces de recuperación para esa cuenta.");
    }

    /** Reenvio publico: tope por IP sumando todos los correos (el limite por correo va aparte). */
    public void checkResendByIp(String clientAddress) {
        checkPerIp(resendsByIp, clientAddress, properties.maxResendsPerIpPerHour(),
                "Pediste demasiados enlaces desde tu red.");
    }

    private void checkPerIp(Map<String, Deque<Instant>> map, String clientAddress,
                            int max, String message) {
        Instant now = clock.instant();
        purgeIfNeeded(map, now.minus(HOUR));

        Deque<Instant> history = map.computeIfAbsent(
                clientAddress == null ? "?" : clientAddress, k -> new ArrayDeque<>());
        synchronized (history) {
            dropOlderThan(history, now.minus(HOUR));

            if (history.size() >= max) {
                long wait = Duration.between(now, history.peekFirst().plus(HOUR)).toSeconds() + 1;
                throw new TooManyRequestsException(
                        message + " Probá de nuevo en " + minutes(wait) + " minuto(s).", wait);
            }

            history.addLast(now);
        }
    }

    /** Registra un intento de verificacion o lanza 429 si la IP excedio el limite. */
    public void checkVerification(String clientAddress) {
        Instant now = clock.instant();
        Instant cutoff = now.minus(properties.verifyWindow());
        purgeIfNeeded(verifications, cutoff);

        Deque<Instant> history = verifications.computeIfAbsent(
                clientAddress == null ? "?" : clientAddress, k -> new ArrayDeque<>());
        synchronized (history) {
            dropOlderThan(history, cutoff);

            if (history.size() >= properties.maxVerifyAttemptsPerIp()) {
                long wait = Duration.between(now, history.peekFirst().plus(properties.verifyWindow())).toSeconds() + 1;
                throw new TooManyRequestsException(
                        "Demasiados intentos de verificación. Probá de nuevo en " + minutes(wait) + " minuto(s).", wait);
            }

            history.addLast(now);
        }
    }

    private static void dropOlderThan(Deque<Instant> history, Instant cutoff) {
        while (!history.isEmpty() && history.peekFirst().isBefore(cutoff)) {
            history.pollFirst();
        }
    }

    /** Evita que el mapa crezca sin limite: cuando se llena, descarta las claves vencidas. */
    private static void purgeIfNeeded(Map<String, Deque<Instant>> map, Instant cutoff) {
        if (map.size() < MAX_TRACKED_KEYS) {
            return;
        }
        map.entrySet().removeIf(entry -> {
            synchronized (entry.getValue()) {
                dropOlderThan(entry.getValue(), cutoff);
                return entry.getValue().isEmpty();
            }
        });
    }

    private static long minutes(long seconds) {
        return Math.max(1, (seconds + 59) / 60);
    }
}
