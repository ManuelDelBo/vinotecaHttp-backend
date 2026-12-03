package com.utn.corralon.features.campaign.dto;

/**
 * Que paso con el correo «al publicar» en UNA publicacion (solo viaja en la respuesta de publicar; no se guarda).
 * Un error de correo nunca revierte la publicacion: la campana queda publicada y este resultado explica el correo.
 *
 * @param code       STARTED, NOT_STARTED, NOT_ALLOWED, MAIL_DISABLED, PROMOTIONS_DISABLED, NO_RECIPIENTS o COULD_NOT_START
 * @param message    explicacion en castellano, lista para mostrar
 * @param recipients clientes a los que se envia (solo en STARTED)
 */
public record PublishEmailOutcomeDTO(Code code, String message, Integer recipients) {

    public enum Code {
        /** El envio empezo (corre en segundo plano). */
        STARTED,
        /** La campana todavia no esta vigente: se publico, pero no se envio el correo. */
        NOT_STARTED,
        /** Quien publica no tiene permiso para enviar correos de campanas (solo ADMIN). */
        NOT_ALLOWED,
        /** El correo esta desactivado en este entorno (MAIL_ENABLED). */
        MAIL_DISABLED,
        /** El envio masivo de promociones esta bloqueado en este entorno. */
        PROMOTIONS_DISABLED,
        /** No hay clientes activos con el correo verificado. */
        NO_RECIPIENTS,
        /** No se pudo iniciar el envio (por ejemplo, cola de envios llena). */
        COULD_NOT_START
    }

    public static PublishEmailOutcomeDTO of(Code code, String message) {
        return new PublishEmailOutcomeDTO(code, message, null);
    }
}
