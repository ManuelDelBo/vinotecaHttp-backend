package com.utn.vinoteca.features.user.dto;

/**
 * Resultado de la eliminacion definitiva.
 *
 * @param outcome DELETED (se borro por completo) o ANONYMIZED (tenia pedidos: se conserva el historial)
 * @param message explicacion para mostrar al administrador
 */
public record UserPurgeResponseDTO(String outcome, String message) {
}
