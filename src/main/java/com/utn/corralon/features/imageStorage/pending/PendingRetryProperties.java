package com.utn.corralon.features.imageStorage.pending;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Reintento de eliminaciones pendientes (prefijo app.storage.pending-retry).
 *
 * @param batchSize          maximo de pendientes por pasada
 * @param maxAttempts        despues de estos intentos la fila queda sin completar para revision manual (no se borra)
 * @param minDelayMinutes    espera tras el primer intento; se duplica en cada fallo, hasta 24 horas. Nunca menor a 5
 *                           minutos, muy por encima del tiempo maximo de una llamada: un pendiente en curso no se retoma
 * @param uploadGraceMinutes margen antes de eliminar una subida que todavia no tiene referencia (puede estar en curso)
 */
@ConfigurationProperties(prefix = "app.storage.pending-retry")
public record PendingRetryProperties(Integer batchSize, Integer maxAttempts, Integer minDelayMinutes,
                                     Integer uploadGraceMinutes) {

    private static final int FLOOR_DELAY_MINUTES = 5;

    public PendingRetryProperties {
        batchSize = batchSize == null || batchSize <= 0 ? 10 : batchSize;
        maxAttempts = maxAttempts == null || maxAttempts <= 0 ? 10 : maxAttempts;
        minDelayMinutes = minDelayMinutes == null ? FLOOR_DELAY_MINUTES : Math.max(minDelayMinutes, FLOOR_DELAY_MINUTES);
        uploadGraceMinutes = uploadGraceMinutes == null ? 15 : Math.max(uploadGraceMinutes, FLOOR_DELAY_MINUTES);
    }

    /** Espera obligatoria despues del intento numero {@code attempts} (desde 1). */
    public Duration delayAfter(int attempts) {
        int doublings = Math.min(Math.max(attempts - 1, 0), 20);
        Duration delay = Duration.ofMinutes((long) minDelayMinutes << doublings);
        return delay.compareTo(Duration.ofHours(24)) > 0 ? Duration.ofHours(24) : delay;
    }
}
