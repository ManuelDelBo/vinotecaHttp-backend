package com.utn.vinoteca.features.campaign.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

/**
 * Alta o edicion de una campana. Las fechas son hora de Argentina (sin zona).
 *
 * @param sendEmailOnPublish «Enviar email al publicar la campana». Nulo = no cambiar (en el alta, desmarcada). Pedirlo
 *                           exige el permiso CAMPAIGN_SEND_EMAIL (ADMIN): lo valida el backend.
 * @param slug direccion de la pagina publica (minusculas, numeros y guiones); si se omite se genera desde el nombre
 */
public record CampaignRequestDTO(
        @NotBlank @Size(max = 255) String name,
        @Size(max = 2000) String description,
        @Size(max = 120) String slug,
        @NotNull LocalDateTime startAt,
        @NotNull LocalDateTime endAt,
        Boolean sendEmailOnPublish) {
}
