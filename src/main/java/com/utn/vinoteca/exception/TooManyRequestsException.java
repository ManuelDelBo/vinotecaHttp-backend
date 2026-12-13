package com.utn.vinoteca.exception;

/**
 * Demasiadas solicitudes de un tipo que se limita (reenvio o verificacion de
 * correo). Se responde 429 con el tiempo que falta para reintentar.
 */
public class TooManyRequestsException extends RuntimeException {

    private final long retryAfterSeconds;

    public TooManyRequestsException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
