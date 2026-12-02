package com.utn.corralon.features.promotion.dto;

import java.time.LocalDateTime;

/** Estado calculado de una promocion o campana segun su interruptor y sus fechas (hora de Argentina). */
public enum PromotionStatus {

    /** Desactivada por el administrador. */
    INACTIVE,

    /** Activa, pero todavia no empezo. */
    SCHEDULED,

    /** Activa y dentro de su vigencia (inicio inclusivo, fin exclusivo). */
    ACTIVE,

    /** Activa, pero su vigencia ya termino. */
    EXPIRED;

    public static PromotionStatus of(boolean active, LocalDateTime startAt, LocalDateTime endAt, LocalDateTime now) {
        if (!active) {
            return INACTIVE;
        }
        if (now.isBefore(startAt)) {
            return SCHEDULED;
        }
        if (!now.isBefore(endAt)) {
            return EXPIRED;
        }
        return ACTIVE;
    }
}
