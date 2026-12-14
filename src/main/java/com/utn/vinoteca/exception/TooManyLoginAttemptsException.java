package com.utn.vinoteca.exception;

/**
 * Demasiados intentos fallidos de inicio de sesion. Se responde 429 con el
 * tiempo que falta para poder reintentar.
 */
public class TooManyLoginAttemptsException extends RuntimeException {

    private final long retryAfterSeconds;

    public TooManyLoginAttemptsException(long retryAfterSeconds) {
        super("Demasiados intentos fallidos. Probá de nuevo en "
                + minutes(retryAfterSeconds) + " minuto(s).");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    private static long minutes(long seconds) {
        return Math.max(1, (seconds + 59) / 60);
    }
}
