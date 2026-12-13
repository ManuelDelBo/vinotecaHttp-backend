package com.utn.vinoteca.features.notifications.dto;

/**
 * Datos del correo de una campana: solo lo que lleva el mensaje.
 *
 * @param name             nombre de la campana
 * @param shortDescription descripcion breve (unos 300 caracteres), o vacia
 * @param slug             direccion publica: el enlace es {sitio}/campaigns/{slug}
 */
public record CampaignEmailContent(String name, String shortDescription, String slug) {
}
